package com.yc.robot.core.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.yc.robot.core.domain.monitoring.ClusterSnapshot;
import com.yc.robot.core.domain.monitoring.DeploymentMetrics;
import com.yc.robot.core.domain.monitoring.PodMetrics;
import com.yc.robot.core.domain.monitoring.RequestRateSnapshot;
import com.yc.robot.core.domain.timeline.PhaseStatus;
import com.yc.robot.core.domain.timeline.TimelineBatchConfig;
import com.yc.robot.core.repository.ClusterSnapshotRepository;
import com.yc.robot.core.service.monitoring.CsvExportService;
import com.yc.robot.core.service.monitoring.K8sMetricsCollector;
import com.yc.robot.core.service.monitoring.RequestRateCollector;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * Serviço de monitoramento de cluster Kubernetes durante execução de timelines.
 *
 * Responsabilidades:
 * - Iniciar/parar monitoramento por timeline (thread dedicada)
 * - Coleta periódica de métricas (a cada X segundos)
 * - Correlação de métricas com fases da timeline
 * - Delegação para collectors (K8s, RequestRate)
 * - Salvamento de snapshots (via repository)
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "robot.cluster-monitoring.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class ClusterMonitoringService {

	private final K8sMetricsCollector k8sCollector;
	private final RequestRateCollector requestRateCollector;
	private final ClusterSnapshotRepository repository;
	@Qualifier("clusterCsvExportService")
	private final CsvExportService csvExportService;

	@Value("${robot.cluster-monitoring.measurement-interval-seconds:5}")
	private int measurementIntervalSeconds;

	/**
	 * Lista de deployments a monitorar (configurável via application.yml).
	 */
	@Value("#{'${robot.cluster-monitoring.deployments}'.split(',')}")
	private List<String> deploymentNames;

	/**
	 * Executor para threads de monitoramento (uma thread por timeline).
	 */
	private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(5);

	/**
	 * Mapa de monitoramentos ativos.
	 *
	 * Key: timelineId
	 * Value: MonitoringContext (contexto do monitoramento)
	 */
	private final Map<String, MonitoringContext> activeMonitorings = new ConcurrentHashMap<>();

	/**
	 * Inicia monitoramento de uma timeline.
	 *
	 * Cria thread dedicada que coleta métricas a cada X segundos.
	 *
	 * @param timelineId ID da timeline
	 * @param config Configuração da timeline
	 */
	public void startMonitoring(String timelineId, TimelineBatchConfig config) {
		if (activeMonitorings.containsKey(timelineId)) {
			log.warn("Monitoramento já ativo para timeline: {}", timelineId);
			return;
		}

		log.info("Iniciando monitoramento de cluster para timeline: {}", timelineId);

		MonitoringContext context = new MonitoringContext(timelineId, config);

		// Agendar coleta periódica
		ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(
				() -> collectSnapshot(context),
				0, // Delay inicial = 0 (coleta imediata)
				measurementIntervalSeconds,
				TimeUnit.SECONDS);

		context.setScheduledFuture(future);
		activeMonitorings.put(timelineId, context);

		log.info("Monitoramento iniciado: timelineId={}, intervalo={}s", timelineId, measurementIntervalSeconds);
	}

	/**
	 * Para monitoramento de uma timeline.
	 *
	 * Ao parar, exporta todos os snapshots coletados para CSV.
	 *
	 * @param timelineId ID da timeline
	 */
	public void stopMonitoring(String timelineId) {
		MonitoringContext context = activeMonitorings.remove(timelineId);

		if (context == null) {
			log.warn("Nenhum monitoramento ativo encontrado para timeline: {}", timelineId);
			return;
		}

		// Cancelar thread de coleta
		if (context.getScheduledFuture() != null) {
			context.getScheduledFuture().cancel(false);
		}

		long totalSnapshots = context.getMeasurementSequence().get();
		log.info("Monitoramento parado: timelineId={}, total de snapshots={}", timelineId, totalSnapshots);

		// Exportar snapshots para CSV
		try {
			List<ClusterSnapshot> snapshots = repository.findByTimelineId(timelineId);
			if (!snapshots.isEmpty()) {
				csvExportService.exportSnapshots(timelineId, snapshots);
				log.info("Exportação CSV concluída para timeline: {}", timelineId);
			} else {
				log.warn("Nenhum snapshot encontrado para exportar: timelineId={}", timelineId);
			}
		} catch (Exception e) {
			log.error("Erro ao exportar snapshots para CSV: timelineId={}, erro={}", timelineId, e.getMessage(), e);
		}
	}

	/**
	 * Marca início de uma fase.
	 *
	 * Atualiza contexto para próximos snapshots incluírem phaseIndex e phaseName.
	 *
	 * @param timelineId ID da timeline
	 * @param phaseIndex Índice da fase (0-based)
	 * @param phaseName Nome da fase
	 */
	public void markPhaseStart(String timelineId, int phaseIndex, String phaseName) {
		MonitoringContext context = activeMonitorings.get(timelineId);

		if (context == null) {
			log.warn("Nenhum monitoramento ativo para marcar início de fase: timelineId={}", timelineId);
			return;
		}

		context.setCurrentPhaseIndex(phaseIndex);
		context.setCurrentPhaseName(phaseName);
		context.setCurrentPhaseStatus(PhaseStatus.RUNNING);

		// Calcular taxa planejada de requisições da fase
		double plannedRate = calculatePlannedRequestRate(context.getConfig(), phaseIndex);
		requestRateCollector.setPlannedRequestsPerMinute(plannedRate);

		// Resetar contadores de requisições
		requestRateCollector.reset();

		log.info("Fase marcada como INICIADA: timelineId={}, phaseIndex={}, phaseName={}, plannedRate={} req/min",
				timelineId, phaseIndex, phaseName, plannedRate);
	}

	/**
	 * Marca fim de uma fase.
	 *
	 * @param timelineId ID da timeline
	 * @param phaseIndex Índice da fase
	 */
	public void markPhaseEnd(String timelineId, int phaseIndex) {
		MonitoringContext context = activeMonitorings.get(timelineId);

		if (context == null) {
			log.warn("Nenhum monitoramento ativo para marcar fim de fase: timelineId={}", timelineId);
			return;
		}

		context.setCurrentPhaseStatus(PhaseStatus.COMPLETED);

		log.info("Fase marcada como FINALIZADA: timelineId={}, phaseIndex={}, phaseName={}",
				timelineId, phaseIndex, context.getCurrentPhaseName());
	}

	/**
	 * Obtém todos os snapshots de uma timeline.
	 *
	 * @param timelineId ID da timeline
	 * @return Lista de snapshots
	 */
	public List<ClusterSnapshot> getSnapshots(String timelineId) {
		return repository.findByTimelineId(timelineId);
	}

	/**
	 * Obtém snapshots de uma fase específica.
	 *
	 * @param timelineId ID da timeline
	 * @param phaseIndex Índice da fase
	 * @return Lista de snapshots da fase
	 */
	public List<ClusterSnapshot> getSnapshotsByPhase(String timelineId, int phaseIndex) {
		return repository.findByTimelineIdAndPhaseIndex(timelineId, phaseIndex);
	}

	/**
	 * Obtém o snapshot mais recente de uma timeline.
	 *
	 * @param timelineId ID da timeline
	 * @return Snapshot mais recente ou null
	 */
	public ClusterSnapshot getLatestSnapshot(String timelineId) {
		return repository.findLatest(timelineId);
	}

	/**
	 * Coleta um snapshot do cluster.
	 *
	 * Executado periodicamente pela thread de monitoramento.
	 *
	 * @param context Contexto do monitoramento
	 */
	private void collectSnapshot(MonitoringContext context) {
		try {
			long sequence = context.getMeasurementSequence().incrementAndGet();

			log.debug("Coletando snapshot #{} para timeline: {}", sequence, context.getTimelineId());

			// 1. Coletar métricas de deployments
			Map<String, DeploymentMetrics> deploymentMetrics = k8sCollector.collectDeploymentMetrics(deploymentNames);

			// 2. Coletar métricas de pods individuais
			Map<String, List<PodMetrics>> podMetrics = k8sCollector.collectPodMetrics(deploymentNames);

			// 3. Coletar taxa de requisições
			RequestRateSnapshot requestRate = requestRateCollector.getSnapshot();

			// 4. Criar snapshot
			ClusterSnapshot snapshot = ClusterSnapshot.builder()
					.snapshotId(UUID.randomUUID().toString())
					.timelineId(context.getTimelineId())
					.phaseIndex(context.getCurrentPhaseIndex())
					.phaseName(context.getCurrentPhaseName())
					.phaseStatus(context.getCurrentPhaseStatus())
					.timestamp(Instant.now())
					.measurementSequence(sequence)
					.deploymentMetrics(deploymentMetrics)
					.podMetrics(podMetrics)
					.requestRate(requestRate)
					.build();

			// 5. Salvar snapshot
			repository.save(snapshot);

			log.debug("Snapshot #{} coletado e salvo: timelineId={}, deployments={}, pods={}, reqRate={} req/min",
					sequence, context.getTimelineId(),
					deploymentMetrics.size(), podMetrics.values().stream().mapToInt(List::size).sum(),
					requestRate.getActualRequestsPerMinute());

		} catch (Exception e) {
			log.error("Erro ao coletar snapshot para timeline {}: {}",
					context.getTimelineId(), e.getMessage(), e);
		}
	}

	/**
	 * Calcula taxa planejada de requisições de uma fase.
	 *
	 * Baseado no número de workflows e duração da fase.
	 *
	 * @param config Configuração da timeline
	 * @param phaseIndex Índice da fase
	 * @return Taxa planejada em requisições/minuto
	 */
	private double calculatePlannedRequestRate(TimelineBatchConfig config, int phaseIndex) {
		if (config == null || config.getPhases() == null || phaseIndex >= config.getPhases().size()) {
			return 0.0;
		}

		var phase = config.getPhases().get(phaseIndex);

		// Calcular total de workflows da fase
		int totalWorkflows = phase.getScenarios().stream()
				.mapToInt(s -> s.getCount() != null ? s.getCount() : 0)
				.sum();

		// Calcular total de comandos por workflow (média)
		double avgCommandsPerWorkflow = phase.getScenarios().stream()
				.filter(s -> s.getWorkflow() != null && s.getWorkflow().getSteps() != null)
				.mapToInt(s -> s.getWorkflow().getSteps().size())
				.average()
				.orElse(1.0);

		// Total de requisições = workflows × comandos/workflow
		double totalRequests = totalWorkflows * avgCommandsPerWorkflow;

		// Duração da fase em minutos
		double durationMinutes = phase.getDurationMinutes() != null ? phase.getDurationMinutes() : 1.0;

		// Taxa = requisições / minutos
		return totalRequests / durationMinutes;
	}

	/**
	 * Registra uma requisição HTTP (chamado externamente por interceptor).
	 *
	 * @param method Método HTTP
	 * @param url URL completa
	 */
	public void recordRequest(String method, String url) {
		requestRateCollector.recordRequest(method, url);
	}

	/**
	 * Cleanup ao destruir o bean (shutdown da aplicação).
	 */
	@PreDestroy
	public void shutdown() {
		log.info("Encerrando ClusterMonitoringService: {} monitoramentos ativos", activeMonitorings.size());

		// Parar todos os monitoramentos ativos
		activeMonitorings.keySet().forEach(this::stopMonitoring);

		// Shutdown do scheduler
		scheduler.shutdown();
		try {
			if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
				scheduler.shutdownNow();
			}
		} catch (InterruptedException e) {
			scheduler.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Contexto de monitoramento de uma timeline.
	 */
	private static class MonitoringContext {
		private final String timelineId;
		private final TimelineBatchConfig config;
		private final AtomicLong measurementSequence = new AtomicLong(0);
		private ScheduledFuture<?> scheduledFuture;

		private volatile Integer currentPhaseIndex;
		private volatile String currentPhaseName;
		private volatile PhaseStatus currentPhaseStatus;

		MonitoringContext(String timelineId, TimelineBatchConfig config) {
			this.timelineId = timelineId;
			this.config = config;
		}

		public String getTimelineId() {
			return timelineId;
		}

		public TimelineBatchConfig getConfig() {
			return config;
		}

		public AtomicLong getMeasurementSequence() {
			return measurementSequence;
		}

		public ScheduledFuture<?> getScheduledFuture() {
			return scheduledFuture;
		}

		public void setScheduledFuture(ScheduledFuture<?> scheduledFuture) {
			this.scheduledFuture = scheduledFuture;
		}

		public Integer getCurrentPhaseIndex() {
			return currentPhaseIndex;
		}

		public void setCurrentPhaseIndex(Integer currentPhaseIndex) {
			this.currentPhaseIndex = currentPhaseIndex;
		}

		public String getCurrentPhaseName() {
			return currentPhaseName;
		}

		public void setCurrentPhaseName(String currentPhaseName) {
			this.currentPhaseName = currentPhaseName;
		}

		public PhaseStatus getCurrentPhaseStatus() {
			return currentPhaseStatus;
		}

		public void setCurrentPhaseStatus(PhaseStatus currentPhaseStatus) {
			this.currentPhaseStatus = currentPhaseStatus;
		}
	}
}
