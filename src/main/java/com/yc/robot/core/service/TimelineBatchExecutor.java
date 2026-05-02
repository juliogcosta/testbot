package com.yc.robot.core.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.springframework.stereotype.Service;

import com.yc.robot.core.domain.batch.BatchMetrics;
import com.yc.robot.core.domain.batch.WorkflowBatchConfig;
import com.yc.robot.core.domain.batch.WorkflowBatchExecution;
import com.yc.robot.core.domain.timeline.PhaseExecution;
import com.yc.robot.core.domain.timeline.PhaseStatus;
import com.yc.robot.core.domain.timeline.TimelineBatchConfig;
import com.yc.robot.core.domain.timeline.TimelineBatchExecution;
import com.yc.robot.core.domain.timeline.TimelinePhase;
import com.yc.robot.core.domain.timeline.TimelineStatus;
import com.yc.robot.core.repository.TimelineBatchExecutionRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Executor de timelines de batches de workflows.
 *
 * Responsabilidades:
 * - Validar configuração de timeline (fases não sobrepostas, duração > 0, etc.)
 * - Criar TimelineBatchExecution e registrar no repository
 * - Executar fases SEQUENCIALMENTE em thread separada (CompletableFuture.runAsync)
 * - Para cada fase:
 *   - Aguardar startAfterMinutes desde o início da timeline
 *   - Criar WorkflowBatchConfig a partir da fase
 *   - Chamar WorkflowBatchExecutor.execute() (CICLO 9)
 *   - Atualizar PhaseExecution com resultado
 *   - Atualizar métricas agregadas
 * - Gerenciar cancelamento (se solicitado)
 *
 * Suporte a Maestro + Persistence-CRS:
 * - Workflows com executionMode="maestro" → MaestroWorkflowExecutor
 * - Workflows com executionMode="direct" (ou null) → WorkflowExecutor (persistence-crs)
 * - Detecção automática via WorkflowExecutor (CICLO 8)
 *
 * CICLO 11 - Timeline Batch Executor
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TimelineBatchExecutor {

	private final WorkflowBatchExecutor batchExecutor;
	private final TimelineBatchExecutionRepository repository;
	private final java.util.Optional<ClusterMonitoringService> clusterMonitoringService;
	private final TimelineDataExportService timelineDataExportService;

	/**
	 * Executa timeline de batches (assíncrono).
	 *
	 * Fluxo:
	 * 1. Validar config
	 * 2. Criar TimelineBatchExecution (status=PENDING)
	 * 3. Salvar no repository
	 * 4. Executar assincronamente em background
	 * 5. Retornar TimelineBatchExecution imediatamente
	 *
	 * @param config Configuração da timeline (fases, scenarios, etc.)
	 * @param timelineName Nome identificador (opcional)
	 * @return TimelineBatchExecution (status=PENDING, muda para RUNNING em background)
	 */
	public TimelineBatchExecution execute(TimelineBatchConfig config, String timelineName) {
		log.info("Iniciando execução de timeline: name={}, totalPhases={}",
				timelineName, config.getPhases().size());

		// 1. Validar config
		validateConfig(config);

		// 2. Criar TimelineBatchExecution
		TimelineBatchExecution execution = createExecution(config, timelineName);

		// 3. Salvar no repository
		repository.save(execution);

		log.info("Timeline registrada: timelineId={}, timelineName={}, totalPhases={}, totalWorkflows={}",
				execution.getTimelineId(), execution.getTimelineName(),
				execution.getTotalPhases(), execution.getTotalWorkflows());

		// 4. Iniciar monitoramento de cluster (se habilitado)
		clusterMonitoringService.ifPresent(service -> {
			try {
				service.startMonitoring(execution.getTimelineId(), config);
			} catch (Exception e) {
				log.warn("Erro ao iniciar monitoramento de cluster: {}", e.getMessage(), e);
			}
		});

		// 5. Executar assincronamente em background
		CompletableFuture.runAsync(() -> executeTimeline(execution, config));

		return execution;
	}

	/**
	 * Cancela timeline em execução.
	 *
	 * Marca timeline como CANCELLED. Fases em execução continuam, mas próximas fases não iniciam.
	 *
	 * @param timelineId ID da timeline a cancelar
	 * @return true se cancelada, false se não encontrada ou já finalizada
	 */
	public boolean cancel(String timelineId) {
		TimelineBatchExecution execution = repository.findById(timelineId);

		if (execution == null) {
			log.warn("Timeline não encontrada para cancelamento: timelineId={}", timelineId);
			return false;
		}

		if (execution.getStatus() != TimelineStatus.RUNNING) {
			log.warn("Timeline não pode ser cancelada (status={}): timelineId={}",
					execution.getStatus(), timelineId);
			return false;
		}

		execution.setStatus(TimelineStatus.CANCELLED);
		repository.save(execution);

		log.info("Timeline cancelada: timelineId={}", timelineId);
		return true;
	}

	/**
	 * Consulta status da timeline.
	 *
	 * @param timelineId ID da timeline
	 * @return TimelineBatchExecution ou null se não encontrada
	 */
	public TimelineBatchExecution getStatus(String timelineId) {
		return repository.findById(timelineId);
	}

	/**
	 * Lista todas as timelines.
	 *
	 * @return Lista de timeline executions
	 */
	public List<TimelineBatchExecution> listAll() {
		return repository.findAll();
	}

	/**
	 * Execução interna da timeline (thread separada - assíncrono).
	 *
	 * Fluxo:
	 * 1. Marcar timeline como RUNNING
	 * 2. Para cada fase:
	 *    - Aguardar até startAfterMinutes
	 *    - Executar fase via WorkflowBatchExecutor
	 *    - Atualizar métricas agregadas
	 *    - Verificar cancelamento
	 * 3. Marcar timeline como COMPLETED/FAILED
	 *
	 * @param execution TimelineBatchExecution a executar
	 * @param config Configuração original da timeline
	 */
	private void executeTimeline(TimelineBatchExecution execution, TimelineBatchConfig config) {
		try {
			execution.setStatus(TimelineStatus.RUNNING);
			execution.setStartTime(Instant.now());
			repository.save(execution);

			log.info("Timeline RUNNING: timelineId={}, totalPhases={}",
					execution.getTimelineId(), execution.getTotalPhases());

			Instant timelineStart = Instant.now();

			// Loop pelas fases
			for (int i = 0; i < execution.getPhases().size(); i++) {
				// Verificar cancelamento
				if (execution.getStatus() == TimelineStatus.CANCELLED) {
					log.info("Timeline cancelada durante execução: timelineId={}", execution.getTimelineId());
					execution.setEndTime(Instant.now());
					execution.setDurationMs(Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis());
					repository.save(execution);
					return;
				}

				PhaseExecution phase = execution.getPhases().get(i);
				TimelinePhase phaseConfig = config.getPhases().get(i);

				execution.setCurrentPhaseIndex(i);
				execution.setCurrentPhase(phase);
				repository.save(execution);

				log.info("=== Iniciando fase {}/{}: {} ===",
						i + 1, execution.getTotalPhases(), phase.getPhaseName());

				// Aguardar até startAfterMinutes (tempo relativo ao início da timeline)
				long delayMs = calculateDelayUntilPhaseStart(timelineStart, phaseConfig);
				if (delayMs > 0) {
					log.info("Aguardando {}ms até início da fase '{}'", delayMs, phase.getPhaseName());
					Thread.sleep(delayMs);
				}

				// Executar fase (passar índice i)
				executePhase(execution, phase, phaseConfig, config, i);

				// Atualizar métricas agregadas
				updateAggregateMetrics(execution);
				repository.save(execution);

				log.info("=== Fase {}/{} finalizada: {} (status={}) ===",
						i + 1, execution.getTotalPhases(), phase.getPhaseName(), phase.getStatus());
			}

			// Finalizar timeline
			execution.setStatus(TimelineStatus.COMPLETED);
			execution.setEndTime(Instant.now());
			execution.setDurationMs(Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis());
			repository.save(execution);

			log.info("Timeline COMPLETADA: timelineId={}, durationMs={}, totalWorkflows={}, successRate={}%",
					execution.getTimelineId(), execution.getDurationMs(),
					execution.getTotalWorkflows(), execution.getSuccessRate());

		} catch (Exception e) {
			log.error("Erro fatal ao executar timeline: timelineId={}", execution.getTimelineId(), e);

			execution.setStatus(TimelineStatus.FAILED);
			execution.setErrorMessage("Erro fatal: " + e.getMessage());
			execution.setEndTime(Instant.now());
			execution.setDurationMs(Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis());
			repository.save(execution);
		} finally {
			// Parar monitoramento de cluster
			clusterMonitoringService.ifPresent(service -> {
				try {
					service.stopMonitoring(execution.getTimelineId());
				} catch (Exception e) {
					log.warn("Erro ao parar monitoramento de cluster: {}", e.getMessage(), e);
				}
			});

			// Exportar todos os dados da timeline
			try {
				timelineDataExportService.exportTimelineData(execution);
			} catch (Exception e) {
				log.error("Erro ao exportar dados da timeline: {}", e.getMessage(), e);
			}
		}
	}

	/**
	 * Executa uma fase individual.
	 *
	 * Fluxo:
	 * 1. Marcar fase como RUNNING
	 * 2. Criar WorkflowBatchConfig a partir da TimelinePhase
	 * 3. Chamar WorkflowBatchExecutor.execute() (CICLO 9)
	 * 4. Aguardar conclusão da fase (duration)
	 * 5. Atualizar PhaseExecution com resultado
	 *
	 * @param execution TimelineBatchExecution (para atualizar)
	 * @param phase PhaseExecution a executar
	 * @param phaseConfig TimelinePhase (configuração original)
	 * @param config TimelineBatchConfig (config global)
	 * @param phaseIndex Índice da fase (0, 1, 2, ...)
	 */
	private void executePhase(TimelineBatchExecution execution, PhaseExecution phase,
			TimelinePhase phaseConfig, TimelineBatchConfig config, int phaseIndex) {

		try {
			phase.setStatus(PhaseStatus.RUNNING);
			phase.setActualStartTime(Instant.now());
			repository.save(execution);

			// Marcar início da fase no monitoramento
			clusterMonitoringService.ifPresent(service -> {
				try {
					service.markPhaseStart(execution.getTimelineId(), phaseIndex, phase.getPhaseName());
				} catch (Exception e) {
					log.warn("Erro ao marcar início de fase no monitoramento: {}", e.getMessage(), e);
				}
			});

			// Criar WorkflowBatchConfig a partir da TimelinePhase
			WorkflowBatchConfig batchConfig = WorkflowBatchConfig.builder()
					.durationMinutes(phaseConfig.getDurationMinutes())
					.scenarios(phaseConfig.getScenarios())
					.randomizeOrder(config.getRandomizeOrder() != null ? config.getRandomizeOrder() : true)
					.distributionStrategy(config.getDistributionStrategy() != null
							? config.getDistributionStrategy()
							: "uniform")
					.build();

			// Executar batch de workflows (CICLO 9) com phaseIndex e phaseName
			log.info("Disparando batch de workflows para fase '{}' (phaseIndex={}, phaseName={}): totalWorkflows={}",
					phase.getPhaseName(), phaseIndex, phase.getPhaseName(), phase.getTotalWorkflows());

			WorkflowBatchExecution batchExecution = batchExecutor.execute(batchConfig, phase.getPhaseName(), phaseIndex, phase.getPhaseName());
			phase.setBatchId(batchExecution.getBatchId());

			log.info("Batch disparado: batchId={}, totalWorkflows={}, delayMs={}",
					batchExecution.getBatchId(), batchExecution.getTotalWorkflowsPlanned(),
					batchExecution.getCalculatedDelayMs());

			// Aguardar duração da fase (workflows estão executando em background)
			long phaseDurationMs = phaseConfig.getDurationMinutes() * 60 * 1000L;
			log.info("Aguardando duração da fase: {}ms ({}min)",
					phaseDurationMs, phaseConfig.getDurationMinutes());

			Thread.sleep(phaseDurationMs);

			// Aguardar até que batch termine de DISPARAR todos workflows
			// Isso garante que calculateMetrics() terá a lista completa de executionIds
			log.info("Aguardando conclusão do disparo de workflows do batch: batchId={}", batchExecution.getBatchId());
			int pollCount = 0;
			while (batchExecution.getStatus() == com.yc.robot.core.domain.batch.BatchStatus.RUNNING) {
				Thread.sleep(100); // Poll a cada 100ms
				pollCount++;
				if (pollCount % 10 == 0) { // Log a cada 1 segundo
					log.debug("Aguardando batch completion: batchId={}, status={}, elapsed={}ms",
							batchExecution.getBatchId(), batchExecution.getStatus(), pollCount * 100);
				}
			}
			log.info("Batch concluiu disparo de workflows: batchId={}, status={}, totalPolls={}",
					batchExecution.getBatchId(), batchExecution.getStatus(), pollCount);

			// Buscar métricas do batch para atualizar completedWorkflows/failedWorkflows
			BatchMetrics metrics = batchExecutor.calculateMetrics(batchExecution);

			phase.setCompletedWorkflows(metrics.getTotalCompleted());
			phase.setFailedWorkflows(metrics.getTotalFailed());
			phase.setStatus(PhaseStatus.COMPLETED);
			phase.setEndTime(Instant.now());
			phase.setDurationMs(Duration.between(phase.getActualStartTime(), phase.getEndTime()).toMillis());
			phase.setProgress(100.0);

			repository.save(execution);

			// Marcar fim da fase no monitoramento
			clusterMonitoringService.ifPresent(service -> {
				try {
					service.markPhaseEnd(execution.getTimelineId(), phaseIndex);
				} catch (Exception e) {
					log.warn("Erro ao marcar fim de fase no monitoramento: {}", e.getMessage(), e);
				}
			});

			log.info("Fase completada: phaseName={}, durationMs={}, completed={}, failed={}, successRate={}%",
					phase.getPhaseName(), phase.getDurationMs(),
					phase.getCompletedWorkflows(), phase.getFailedWorkflows(),
					String.format("%.2f", metrics.getSuccessRate() * 100));

		} catch (Exception e) {
			log.error("Erro ao executar fase '{}': {}", phase.getPhaseName(), e.getMessage(), e);

			phase.setStatus(PhaseStatus.FAILED);
			phase.setEndTime(Instant.now());
			phase.setDurationMs(phase.getActualStartTime() != null
					? Duration.between(phase.getActualStartTime(), phase.getEndTime()).toMillis()
					: 0L);

			repository.save(execution);
		}
	}

	/**
	 * Calcula delay até início da fase (baseado em startAfterMinutes).
	 *
	 * @param timelineStart Instante de início da timeline
	 * @param phase TimelinePhase (config)
	 * @return Delay em milissegundos (0 se fase já passou do tempo de início)
	 */
	private long calculateDelayUntilPhaseStart(Instant timelineStart, TimelinePhase phase) {
		Instant now = Instant.now();
		long elapsedMs = Duration.between(timelineStart, now).toMillis();

		long phaseStartMs = parseStartAfterMinutesToMs(phase.getStartAfterMinutes());
		long delayMs = phaseStartMs - elapsedMs;

		return Math.max(0, delayMs); // Não retornar delay negativo
	}

	/**
	 * Parseia startAfterMinutes para milissegundos.
	 *
	 * Formatos aceitos:
	 * - "0", "2", "5" → inteiro = minutos
	 * - "1:30" → m:s = minutos:segundos
	 * - "0:45" → m:s = 0 minutos e 45 segundos
	 *
	 * @param startAfter String no formato "m" ou "m:s"
	 * @return Tempo total em milissegundos
	 * @throws IllegalArgumentException se formato inválido
	 */
	private long parseStartAfterMinutesToMs(String startAfter) {
		if (startAfter == null || startAfter.isBlank()) {
			throw new IllegalArgumentException("startAfterMinutes não pode ser nulo ou vazio");
		}

		try {
			// Formato "m:s" (ex: "1:30" = 1min 30s)
			if (startAfter.contains(":")) {
				String[] parts = startAfter.split(":");
				if (parts.length != 2) {
					throw new IllegalArgumentException(
							"Formato inválido para startAfterMinutes: '" + startAfter + "'. Use 'm:s' (ex: '1:30')");
				}

				int minutes = Integer.parseInt(parts[0].trim());
				int seconds = Integer.parseInt(parts[1].trim());

				if (minutes < 0 || seconds < 0 || seconds >= 60) {
					throw new IllegalArgumentException(
							"Valores inválidos em startAfterMinutes: '" + startAfter + "'. Segundos devem ser 0-59.");
				}

				return (minutes * 60L + seconds) * 1000L;
			}

			// Formato simples "m" (ex: "2" = 2 minutos)
			int minutes = Integer.parseInt(startAfter.trim());
			if (minutes < 0) {
				throw new IllegalArgumentException(
						"startAfterMinutes não pode ser negativo: '" + startAfter + "'");
			}

			return minutes * 60L * 1000L;

		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(
					"Formato inválido para startAfterMinutes: '" + startAfter + "'. Use 'm' ou 'm:s' (ex: '2' ou '1:30')",
					e);
		}
	}

	/**
	 * Atualiza métricas agregadas da timeline baseado em PhaseExecutions.
	 *
	 * Calcula:
	 * - completedWorkflows (soma de todas as fases)
	 * - failedWorkflows (soma de todas as fases)
	 * - successRate (%)
	 * - progress (% de fases completadas)
	 *
	 * @param execution TimelineBatchExecution a atualizar
	 */
	private void updateAggregateMetrics(TimelineBatchExecution execution) {
		int totalCompleted = 0;
		int totalFailed = 0;
		int phasesCompleted = 0;

		for (PhaseExecution phase : execution.getPhases()) {
			if (phase.getCompletedWorkflows() != null) {
				totalCompleted += phase.getCompletedWorkflows();
			}
			if (phase.getFailedWorkflows() != null) {
				totalFailed += phase.getFailedWorkflows();
			}
			if (phase.getStatus() == PhaseStatus.COMPLETED) {
				phasesCompleted++;
			}
		}

		execution.setCompletedWorkflows(totalCompleted);
		execution.setFailedWorkflows(totalFailed);

		// Taxa de sucesso
		int totalFinished = totalCompleted + totalFailed;
		if (totalFinished > 0) {
			execution.setSuccessRate((totalCompleted * 100.0) / totalFinished);
		} else {
			execution.setSuccessRate(0.0);
		}

		// Progresso geral (baseado em fases completadas)
		if (execution.getTotalPhases() > 0) {
			execution.setProgress((phasesCompleted * 100.0) / execution.getTotalPhases());
		} else {
			execution.setProgress(0.0);
		}

		log.debug("Métricas agregadas atualizadas: completedWorkflows={}, failedWorkflows={}, " +
						"successRate={}%, progress={}%",
				totalCompleted, totalFailed, execution.getSuccessRate(), execution.getProgress());
	}

	/**
	 * Cria TimelineBatchExecution a partir de config.
	 *
	 * Pré-popula PhaseExecutions (status=PENDING) e calcula totais.
	 *
	 * @param config TimelineBatchConfig
	 * @param timelineName Nome da timeline
	 * @return TimelineBatchExecution pronto para execução
	 */
	private TimelineBatchExecution createExecution(TimelineBatchConfig config, String timelineName) {
		List<PhaseExecution> phaseExecutions = new ArrayList<>();
		int totalWorkflows = 0;

		for (TimelinePhase phaseConfig : config.getPhases()) {
			// Calcular total de workflows da fase
			int phaseWorkflows = phaseConfig.getScenarios().stream()
					.mapToInt(s -> s.getCount() != null ? s.getCount() : 0)
					.sum();

			totalWorkflows += phaseWorkflows;

			// Detectar tipo de executor (primeiro workflow da fase)
			String executorType = "direct"; // Default
			if (!phaseConfig.getScenarios().isEmpty()) {
				var firstWorkflow = phaseConfig.getScenarios().get(0).getWorkflow();
				if (firstWorkflow != null && firstWorkflow.getConfig() != null) {
					String mode = firstWorkflow.getConfig().getExecutionMode();
					if ("maestro".equals(mode)) {
						executorType = "maestro";
					}
				}
			}

			// Criar PhaseExecution
			long startAfterMs = parseStartAfterMinutesToMs(phaseConfig.getStartAfterMinutes());
			PhaseExecution phaseExec = PhaseExecution.builder()
					.phaseId(UUID.randomUUID().toString())
					.phaseName(phaseConfig.getPhaseName())
					.status(PhaseStatus.PENDING)
					.scheduledStartTime(Instant.now().plusMillis(startAfterMs))
					.totalWorkflows(phaseWorkflows)
					.completedWorkflows(0)
					.failedWorkflows(0)
					.progress(0.0)
					.executorType(executorType)
					.scenarios(phaseConfig.getScenarios())  // Incluir scenarios para exibição no dashboard
					.build();

			phaseExecutions.add(phaseExec);
		}

		return TimelineBatchExecution.builder()
				.timelineId(UUID.randomUUID().toString())
				.timelineName(timelineName)
				.status(TimelineStatus.PENDING)
				.phases(phaseExecutions)
				.totalPhases(config.getPhases().size())
				.totalWorkflows(totalWorkflows)
				.completedWorkflows(0)
				.failedWorkflows(0)
				.successRate(0.0)
				.progress(0.0)
				.config(config)
				.build();
	}

	/**
	 * Valida configuração da timeline.
	 *
	 * Validações:
	 * - phases não vazio
	 * - cada fase tem durationMinutes > 0
	 * - cada fase tem scenarios não vazio
	 * - startAfterMinutes não sobrepõem (opcional - warning apenas)
	 *
	 * @param config TimelineBatchConfig a validar
	 * @throws IllegalArgumentException se validação falhar
	 */
	private void validateConfig(TimelineBatchConfig config) {
		if (config.getPhases() == null || config.getPhases().isEmpty()) {
			throw new IllegalArgumentException("phases não pode estar vazio");
		}

		for (int i = 0; i < config.getPhases().size(); i++) {
			TimelinePhase phase = config.getPhases().get(i);

			if (phase.getDurationMinutes() == null || phase.getDurationMinutes() <= 0) {
				throw new IllegalArgumentException(
						String.format("Fase %d (%s): durationMinutes deve ser > 0",
								i, phase.getPhaseName()));
			}

			if (phase.getScenarios() == null || phase.getScenarios().isEmpty()) {
				throw new IllegalArgumentException(
						String.format("Fase %d (%s): scenarios não pode estar vazio",
								i, phase.getPhaseName()));
			}

			if (phase.getStartAfterMinutes() == null || phase.getStartAfterMinutes().isBlank()) {
				throw new IllegalArgumentException(
						String.format("Fase %d (%s): startAfterMinutes não pode ser nulo ou vazio",
								i, phase.getPhaseName()));
			}

			// Validar formato (tenta parsear)
			try {
				parseStartAfterMinutesToMs(phase.getStartAfterMinutes());
			} catch (IllegalArgumentException e) {
				throw new IllegalArgumentException(
						String.format("Fase %d (%s): %s", i, phase.getPhaseName(), e.getMessage()), e);
			}
		}

		// Validar não-sobreposição (warning apenas)
		for (int i = 0; i < config.getPhases().size() - 1; i++) {
			TimelinePhase current = config.getPhases().get(i);
			TimelinePhase next = config.getPhases().get(i + 1);

			long currentStartMs = parseStartAfterMinutesToMs(current.getStartAfterMinutes());
			long currentEndMs = currentStartMs + (current.getDurationMinutes() * 60 * 1000L);
			long nextStartMs = parseStartAfterMinutesToMs(next.getStartAfterMinutes());

			if (nextStartMs < currentEndMs) {
				log.warn("ATENÇÃO: Fase '{}' pode sobrepor com fase '{}' (currentEnd={}s, nextStart={}s). " +
								"Recomendado: ajustar startAfterMinutes da fase '{}'",
						current.getPhaseName(), next.getPhaseName(),
						currentEndMs / 1000, nextStartMs / 1000, next.getPhaseName());
			}
		}

		log.info("Configuração de timeline validada: {} fases OK", config.getPhases().size());
	}
}
