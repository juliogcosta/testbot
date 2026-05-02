package com.yc.robot.core.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.yc.robot.core.domain.override.CommandAttributeOverride;
import com.yc.robot.core.domain.workflow.StepExecution;
import com.yc.robot.core.domain.workflow.StepStatus;
import com.yc.robot.core.domain.workflow.Workflow;
import com.yc.robot.core.domain.workflow.WorkflowExecution;
import com.yc.robot.core.domain.workflow.WorkflowStatus;
import com.yc.robot.core.domain.workflow.WorkflowStep;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.repository.CommandAttributeOverrideRepository;
import com.yc.robot.core.repository.VirtualAggregateRepository;
import com.yc.robot.core.repository.WorkflowExecutionRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Orquestrador de execução de workflows CQRS.
 *
 * CICLO 2: Execução síncrona sequencial (1 agregado, aggregateCount=1)
 * CICLO 3: Execução assíncrona (CompletableFuture)
 * CICLO 4: Execução multi-agregado (N agregados)
 * CICLO 7: Execução paralela de steps (ThreadPoolExecutor + análise de dependências)
 *
 * Responsabilidades:
 * - Validar workflow (estrutura, dependências)
 * - Resolver virtualIdRefs → virtualIds reais
 * - Executar steps sequencialmente ou em paralelo (baseado em config)
 * - Analisar grafo de dependências e agrupar steps por níveis
 * - Gerenciar overrides globais
 * - Atualizar WorkflowExecution com progresso
 * - Tratar erros e stopOnError
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowExecutor {

	private final CommandExecutor commandExecutor;
	private final SpecificationService specificationService;
	private final VirtualAggregateRepository virtualAggregateRepository;
	private final CommandAttributeOverrideRepository commandOverrideRepository;
	private final WorkflowExecutionRepository workflowExecutionRepository;
	private final MetricsCollectorService metricsCollectorService;
	private final com.yc.robot.core.service.maestro.MaestroWorkflowExecutor maestroWorkflowExecutor;
	private final EntityStepExecutor entityStepExecutor;
	private final AuthService authService;

	// Contador global de virtualIds (thread-safe)
	private final AtomicInteger nextVirtualId = new AtomicInteger(1);

	/**
	 * Executa workflow síncronamente (CICLO 2 e 4).
	 *
	 * CICLO 2: aggregateCount=1 (default) - executa workflow para 1 agregado
	 * CICLO 4: aggregateCount > 1 - executa workflow para N agregados (cria AggregateExecution)
	 *
	 * Fluxo:
	 * 1. Validar workflow
	 * 2. Marcar como RUNNING
	 * 3. Resolver virtualIdRefs → virtualIds base
	 * 4. Registrar overrides globais (se existirem)
	 * 5. Se aggregateCount=1: executar steps sequencialmente (CICLO 2)
	 * 6. Se aggregateCount > 1: executar workflow N vezes (CICLO 4)
	 * 7. Atualizar status final (COMPLETED, FAILED, PARTIAL)
	 *
	 * @param execution WorkflowExecution (status=PENDING)
	 * @return WorkflowExecution atualizado (com stepExecutions ou subExecutions)
	 */
	public WorkflowExecution executeSynchronous(WorkflowExecution execution) {
		Workflow workflow = execution.getWorkflow();

		// CICLO 8: Routing - detectar modo de execução
		String executionMode = workflow.getConfig().getExecutionMode();
		if ("maestro".equals(executionMode)) {
			log.info("=== Modo de execução: MAESTRO (CICLO 8) ===");
			log.info("Delegando execução para MaestroWorkflowExecutor: workflowName={}", workflow.getWorkflowName());

			// Delegar para MaestroWorkflowExecutor
			maestroWorkflowExecutor.executeSynchronous(execution);

			// MaestroWorkflowExecutor já atualizou execution (status, stepExecutions, etc.)
			// Apenas retornar
			return execution;
		}

		// Modo "direct" (padrão - CICLO 2-7)
		log.info("=== Modo de execução: DIRECT (CICLO 2-7) ===");

		Integer aggregateCount = workflow.getConfig().getAggregateCount();

		// Default: aggregateCount=1 (CICLO 2)
		if (aggregateCount == null || aggregateCount <= 1) {
			aggregateCount = 1;
		}

		log.info("=== Iniciando execução síncrona de workflow: {} (aggregateCount={}) ===",
			workflow.getWorkflowName(), aggregateCount);

		Instant startTime = Instant.now();
		execution.setStartTime(startTime);
		execution.setStatus(WorkflowStatus.RUNNING);
		workflowExecutionRepository.save(execution);

		try {
			// 1. Validar especificações carregadas
			if (!specificationService.isLoaded()) {
				throw new IllegalStateException(
					"Especificações não carregadas. Execute POST /specs/load antes de executar workflow.");
			}

			// 2. Resolver virtualIdRefs → virtualIds base (primeiro ID de cada ref)
			Map<String, Integer> baseVirtualIdMap = resolveVirtualIdRefs(workflow);
			log.info("VirtualIds base mapeados: {}", baseVirtualIdMap);

			// 3. Registrar overrides globais (se existirem)
			if (workflow.getOverrides() != null && !workflow.getOverrides().isEmpty()) {
				registerGlobalOverrides(workflow, baseVirtualIdMap);
			}

			// 4. Executar baseado em aggregateCount
			if (aggregateCount == 1) {
				// CICLO 2: Execução simples (1 agregado)
				executeForSingleAggregate(execution, workflow, baseVirtualIdMap);
			} else {
				// CICLO 4: Execução múltipla (N agregados)
				executeForMultipleAggregates(execution, workflow, baseVirtualIdMap, aggregateCount);
			}

			// 5. Determinar status final
			Instant endTime = Instant.now();
			execution.setEndTime(endTime);
			execution.setDurationMs(Duration.between(startTime, endTime).toMillis());

			// Status final baseado em stepExecutions (aggregateCount=1) ou subExecutions (aggregateCount>1)
			if (aggregateCount == 1) {
				determineStatusFromSteps(execution);
			} else {
				determineStatusFromAggregates(execution);
			}

			// CICLO 5: Coletar métricas se habilitado
			if (workflow.getConfig().getCollectMetrics() != null && workflow.getConfig().getCollectMetrics()) {
				log.debug("Coletando métricas do workflow: {}", execution.getExecutionId());
				metricsCollectorService.recordWorkflowExecution(execution);
			}

			workflowExecutionRepository.save(execution);
			return execution;

		} catch (Exception e) {
			log.error("Erro fatal ao executar workflow: {}", e.getMessage(), e);

			Instant endTime = Instant.now();
			execution.setEndTime(endTime);
			execution.setDurationMs(Duration.between(startTime, endTime).toMillis());
			execution.setStatus(WorkflowStatus.FAILED);
			execution.setErrorMessage("Erro fatal: " + e.getMessage());

			// CICLO 5: Coletar métricas mesmo em caso de falha (se habilitado)
			if (workflow.getConfig().getCollectMetrics() != null && workflow.getConfig().getCollectMetrics()) {
				try {
					log.debug("Coletando métricas do workflow que falhou: {}", execution.getExecutionId());
					metricsCollectorService.recordWorkflowExecution(execution);
				} catch (Exception metricsError) {
					log.warn("Erro ao coletar métricas do workflow que falhou: {}", metricsError.getMessage());
				}
			}

			workflowExecutionRepository.save(execution);
			throw new RuntimeException("Erro ao executar workflow: " + e.getMessage(), e);
		}
	}

	/**
	 * Executa workflow assíncronamente (CICLO 3).
	 *
	 * Fluxo:
	 * 1. Salva execution com status=PENDING
	 * 2. Retorna execution imediatamente (com executionId)
	 * 3. Executa workflow em background thread (CompletableFuture)
	 * 4. Cliente pode consultar status via GET /workflows/{executionId}
	 *
	 * @param execution WorkflowExecution (status=PENDING)
	 * @return WorkflowExecution com executionId (status=PENDING, depois vira RUNNING)
	 */
	public WorkflowExecution executeAsynchronous(WorkflowExecution execution) {
		Workflow workflow = execution.getWorkflow();
		log.info("=== Iniciando execução ASSÍNCRONA de workflow: {} ===", workflow.getWorkflowName());

		// Executar em background (não bloqueia)
		CompletableFuture.runAsync(() -> {
			try {
				log.info("Background thread iniciada para workflow: {}", execution.getExecutionId());
				executeSynchronous(execution);
				log.info("Background thread finalizada para workflow: {}", execution.getExecutionId());
			} catch (Exception e) {
				log.error("Erro na execução assíncrona do workflow {}: {}",
					execution.getExecutionId(), e.getMessage(), e);
			}
		});

		// Retornar imediatamente (execução acontece em background)
		log.info("Workflow {} submetido para execução assíncrona. executionId={}",
			workflow.getWorkflowName(), execution.getExecutionId());

		return execution;
	}

	/**
	 * Resolve virtualIdRefs lógicos → virtualIds reais.
	 *
	 * CICLO 2: Simples - 1 virtualId por ref
	 * CICLO 4: Complexo - N virtualIds por ref (aggregateCount > 1)
	 *
	 * @param workflow Workflow
	 * @return Map de virtualIdRef → virtualId real
	 */
	private Map<String, Integer> resolveVirtualIdRefs(Workflow workflow) {
		Map<String, Integer> map = new HashMap<>();

		for (WorkflowStep step : workflow.getSteps()) {
			String ref = step.getVirtualIdRef();

			// Se ref já mapeado, reutilizar
			if (map.containsKey(ref)) {
				continue;
			}

			// Alocar novo virtualId
			int virtualId = nextVirtualId.getAndIncrement();
			map.put(ref, virtualId);
			log.debug("VirtualIdRef '{}' → virtualId={}", ref, virtualId);
		}

		return map;
	}

	/**
	 * Registra overrides globais do workflow (aplicados a todos steps).
	 *
	 * @param workflow Workflow
	 * @param virtualIdMap Mapeamento de refs
	 */
	private void registerGlobalOverrides(Workflow workflow, Map<String, Integer> virtualIdMap) {
		log.info("Registrando overrides globais: {} atributos", workflow.getOverrides().size());

		// Para cada step, registrar override
		// NOTA: Por enquanto, usamos mesmo override para TODOS comandos
		// Discussão sobre overrides por step será feita posteriormente

		var aggSpec = specificationService.getCurrentSpec();

		for (WorkflowStep step : workflow.getSteps()) {
			CommandAttributeOverride override = CommandAttributeOverride.builder()
				.tenantId(workflow.getTenantId())
				.queryTenantId(workflow.getTenantId()) // Mesmo tenant por enquanto
				.orgName(aggSpec.getOrgName())
				.projectName(aggSpec.getProjectName())
				.boundedContext(aggSpec.getBoundedContextName())
				.aggregateName(aggSpec.getAggregateType())
				.commandName(step.getCommandName())
				.overrides(workflow.getOverrides())
				.description("Override global do workflow: " + workflow.getWorkflowName())
				.build();

			commandOverrideRepository.registerOverride(override);
			log.debug("Override registrado para comando: {}", step.getCommandName());
		}
	}

	/**
	 * Verifica se dependências de um step foram satisfeitas.
	 *
	 * @param step Step a verificar
	 * @param execution WorkflowExecution atual
	 * @return true se todas dependências completaram com sucesso
	 */
	private boolean areDependenciesSatisfied(WorkflowStep step, WorkflowExecution execution) {
		if (step.getDependsOn() == null || step.getDependsOn().isEmpty()) {
			return true; // Sem dependências
		}

		for (Integer dependsOnStepId : step.getDependsOn()) {
			// Buscar stepExecution com esse stepId
			StepExecution dependency = execution.getStepExecutions().stream()
				.filter(s -> s.getStepId().equals(dependsOnStepId))
				.findFirst()
				.orElse(null);

			if (dependency == null) {
				log.warn("Dependência não encontrada: stepId={}", dependsOnStepId);
				return false;
			}

			if (dependency.getStatus() != StepStatus.SUCCESS) {
				log.warn("Dependência não completou com sucesso: stepId={}, status={}",
					dependsOnStepId, dependency.getStatus());
				return false;
			}
		}

		return true;
	}

	/**
	 * Executa um step individual.
	 *
	 * @param step WorkflowStep a executar
	 * @param workflow Workflow completo (para contexto)
	 * @param virtualIdMap Mapeamento de refs
	 * @param executionId ID do workflow execution (para rastreamento HTTP - CICLO 10)
	 * @param phaseIndex Índice da fase da timeline batch (null se não for timeline)
	 * @param phaseName Nome descritivo da fase da timeline batch (null se não for timeline)
	 * @return StepExecution com resultado
	 */
	private StepExecution executeStep(WorkflowStep step, Workflow workflow, Map<String, Integer> virtualIdMap, String executionId, Integer phaseIndex, String phaseName) {
		// Rotear baseado em stepType
		String stepType = step.getStepType() != null ? step.getStepType() : "cqrs-command";

		if ("entity-create".equals(stepType)) {
			log.info(">>> Executando entity-create step {}: {} (mode={})", step.getStepId(), step.getEntityName(), step.getMode());
			return executeEntityCreateStep(step, workflow, executionId, phaseIndex, phaseName);
		}

		// stepType="cqrs-command" (default) - lógica CQRS original
		log.info(">>> Executando step {}: {} (ref={})", step.getStepId(), step.getCommandName(),
			step.getVirtualIdRef());

		Instant stepStart = Instant.now();

		StepExecution stepExecution = StepExecution.builder()
			.stepId(step.getStepId())
			.commandName(step.getCommandName())
			.virtualIdRef(step.getVirtualIdRef())
			.status(StepStatus.RUNNING)
			.startTime(stepStart)
			.build();

		try {
			// Resolver virtualId
			Integer virtualId = virtualIdMap.get(step.getVirtualIdRef());
			if (virtualId == null) {
				throw new IllegalStateException("VirtualIdRef não mapeado: " + step.getVirtualIdRef());
			}

			stepExecution.setVirtualId(virtualId);

			// Criar GenerationContext
			var aggSpec = specificationService.getCurrentSpec();
			GenerationContext context = GenerationContext.builder()
				.virtualId(virtualId)
				.commandName(step.getCommandName())
				.tenantId(workflow.getTenantId())
				.aggregateFullyQualifiedName(
					aggSpec.getOrgName() + "." + aggSpec.getProjectName() + "." +
					aggSpec.getBoundedContextName() + "." + aggSpec.getAggregateType()
				)
				.orgName(aggSpec.getOrgName())
				.projectName(aggSpec.getProjectName())
				.boundedContext(aggSpec.getBoundedContextName())
				.aggregateName(aggSpec.getAggregateType())
				.build();

			// CICLO 10: Setar contexto para rastreamento HTTP (incluindo phaseIndex e phaseName se disponíveis)
			ExecutionContext.set(executionId, step.getStepId(), aggSpec.getBoundedContextName(),
				aggSpec.getAggregateType(), step.getCommandName(), workflow.getTenantId(),
				null, phaseIndex, phaseName);

			Map<String, Object> result;
			try {
				// Executar comando via CommandExecutor
				result = commandExecutor.executeCommand(
					virtualId,
					step.getCommandName(),
					context,
					false // dryRun=false (executar de verdade)
				);
			} finally {
				// Limpar contexto (evita memory leak)
				ExecutionContext.clear();
			}

			// Extrair aggregateId do resultado
			String aggregateId = (String) result.get("aggregateId");
			stepExecution.setAggregateId(aggregateId);

			// Sucesso
			Instant stepEnd = Instant.now();
			stepExecution.setStatus(StepStatus.SUCCESS);
			stepExecution.setEndTime(stepEnd);
			stepExecution.setDurationMs(Duration.between(stepStart, stepEnd).toMillis());

			log.info("<<< Step {} SUCESSO: aggregateId={}, duration={}ms",
				step.getStepId(), aggregateId, stepExecution.getDurationMs());

			return stepExecution;

		} catch (Exception e) {
			log.error("<<< Step {} FALHOU: {}", step.getStepId(), e.getMessage(), e);

			Instant stepEnd = Instant.now();
			stepExecution.setStatus(StepStatus.FAILED);
			stepExecution.setEndTime(stepEnd);
			stepExecution.setDurationMs(Duration.between(stepStart, stepEnd).toMillis());
			stepExecution.setErrorMessage(e.getMessage());
			stepExecution.setErrorStackTrace(getStackTraceAsString(e));

			return stepExecution;
		}
	}

	/**
	 * Executa step de criação de entidade (stepType="entity-create").
	 *
	 * @param step WorkflowStep com stepType="entity-create"
	 * @param workflow Workflow completo (para contexto)
	 * @param executionId ID do workflow execution (para rastreamento)
	 * @param phaseIndex Índice da fase da timeline batch (null se não for timeline)
	 * @param phaseName Nome descritivo da fase da timeline batch (null se não for timeline)
	 * @return StepExecution com resultado
	 */
	private StepExecution executeEntityCreateStep(WorkflowStep step, Workflow workflow, String executionId, Integer phaseIndex, String phaseName) {
		Instant stepStart = Instant.now();

		StepExecution stepExecution = StepExecution.builder()
			.stepId(step.getStepId())
			.commandName(step.getEntityName()) // Usar entityName ao invés de commandName
			.virtualIdRef(null) // Entity-create não usa virtualIdRef
			.status(StepStatus.RUNNING)
			.startTime(stepStart)
			.build();

		try {
			// Obter token de autenticação
			String authToken = authService.getCurrentToken();
			if (authToken == null || authToken.trim().isEmpty()) {
				throw new IllegalStateException(
					"Token de autenticação não encontrado. Execute POST /auth/login antes de executar workflows com entity-create.");
			}

			// Setar contexto para rastreamento HTTP (CICLO 10 + CICLO 11)
			ExecutionContext.set(
				executionId,
				step.getStepId(),
				null,  // boundedContext não se aplica a entity-create
				null,  // aggregateName não se aplica
				step.getEntityName(),  // commandName = entityName para entity-create
				workflow.getTenantId(),
				null,  // toElement não se aplica
				phaseIndex,
				phaseName
			);

			Map<String, Object> result;
			try {
				// Executar criação de entidade
				result = entityStepExecutor.executeEntityCreate(step, authToken, workflow.getTenantId());
			} finally {
				// Limpar contexto (evita memory leak)
				ExecutionContext.clear();
			}

			// Extrair ID da entidade criada
			Object entityId = result.get("id");
			stepExecution.setAggregateId(entityId != null ? entityId.toString() : null);

			// Sucesso
			Instant stepEnd = Instant.now();
			stepExecution.setStatus(StepStatus.SUCCESS);
			stepExecution.setEndTime(stepEnd);
			stepExecution.setDurationMs(Duration.between(stepStart, stepEnd).toMillis());

			log.info("<<< Entity-create step {} SUCESSO: entityName={}, id={}, duration={}ms",
				step.getStepId(), step.getEntityName(), entityId, stepExecution.getDurationMs());

			return stepExecution;

		} catch (Exception e) {
			log.error("<<< Entity-create step {} FALHOU: {}", step.getStepId(), e.getMessage(), e);

			Instant stepEnd = Instant.now();
			stepExecution.setStatus(StepStatus.FAILED);
			stepExecution.setEndTime(stepEnd);
			stepExecution.setDurationMs(Duration.between(stepStart, stepEnd).toMillis());
			stepExecution.setErrorMessage(e.getMessage());
			stepExecution.setErrorStackTrace(getStackTraceAsString(e));

			return stepExecution;
		}
	}

	/**
	 * Cria StepExecution com status SKIPPED.
	 *
	 * @param step Step que foi pulado
	 * @param virtualIdMap Mapeamento de refs
	 * @param reason Razão do skip
	 * @return StepExecution com status=SKIPPED
	 */
	private StepExecution createSkippedStepExecution(WorkflowStep step,
			Map<String, Integer> virtualIdMap, String reason) {

		Integer virtualId = virtualIdMap.get(step.getVirtualIdRef());

		return StepExecution.builder()
			.stepId(step.getStepId())
			.commandName(step.getCommandName())
			.virtualIdRef(step.getVirtualIdRef())
			.virtualId(virtualId)
			.status(StepStatus.SKIPPED)
			.startTime(Instant.now())
			.endTime(Instant.now())
			.durationMs(0L)
			.errorMessage(reason)
			.build();
	}

	/**
	 * Executa workflow para um único agregado.
	 *
	 * CICLO 2: Execução sequencial (default)
	 * CICLO 7: Execução paralela (se parallelExecution=true)
	 *
	 * @param execution WorkflowExecution
	 * @param workflow Workflow
	 * @param virtualIdMap Mapeamento de virtualIdRefs
	 * @throws Exception se erro fatal
	 */
	private void executeForSingleAggregate(WorkflowExecution execution, Workflow workflow,
			Map<String, Integer> virtualIdMap) throws Exception {

		Boolean parallelExecution = workflow.getConfig().getParallelExecution();

		if (parallelExecution != null && parallelExecution) {
			// CICLO 7: Execução paralela
			log.info("Executando workflow para agregado único (CICLO 7 - PARALELO)");
			executeStepsInParallel(execution, workflow, virtualIdMap);
		} else {
			// CICLO 2: Execução sequencial (default)
			log.info("Executando workflow para agregado único (CICLO 2 - SEQUENCIAL)");
			executeStepsSequentially(execution, workflow, virtualIdMap);
		}
	}

	/**
	 * Executa steps sequencialmente (CICLO 2 - lógica original preservada).
	 *
	 * @param execution WorkflowExecution
	 * @param workflow Workflow
	 * @param virtualIdMap Mapeamento de virtualIdRefs
	 * @throws Exception se erro fatal
	 */
	private void executeStepsSequentially(WorkflowExecution execution, Workflow workflow,
			Map<String, Integer> virtualIdMap) throws Exception {

		// Executar steps sequencialmente (lógica original do CICLO 2)
		for (WorkflowStep step : workflow.getSteps()) {
			// Verificar dependências
			if (!areDependenciesSatisfied(step, execution)) {
				log.warn("Dependências não satisfeitas para step {}: {}. Marcando como SKIPPED.",
					step.getStepId(), step.getDependsOn());

				StepExecution stepExecution = createSkippedStepExecution(step, virtualIdMap,
					"Dependências não satisfeitas");
				execution.getStepExecutions().add(stepExecution);
				workflowExecutionRepository.save(execution);
				continue;
			}

			// Executar step
			StepExecution stepExecution = executeStep(step, workflow, virtualIdMap, execution.getExecutionId(), execution.getPhaseIndex(), execution.getPhaseName());
			execution.getStepExecutions().add(stepExecution);
			workflowExecutionRepository.save(execution);

			// Verificar falha
			if (stepExecution.getStatus() == StepStatus.FAILED) {
				log.error("Step {} falhou: {}", step.getStepId(), stepExecution.getErrorMessage());

				// Parar se stopOnError=true
				Boolean stopOnError = workflow.getConfig().getStopOnError();
				if (stopOnError != null && stopOnError) {
					log.warn("stopOnError=true - interrompendo workflow");
					break;
				}
			}

			// Delay entre comandos (se configurado)
			Integer delay = workflow.getConfig().getDelayBetweenCommands();
			if (delay != null && delay > 0) {
				Thread.sleep(delay);
			}
		}
	}

	/**
	 * Executa steps em paralelo (CICLO 7).
	 *
	 * Algoritmo:
	 * 1. Analisa grafo de dependências
	 * 2. Agrupa steps por níveis (Level 0: sem deps, Level 1: depende de Level 0, etc.)
	 * 3. Executa cada nível em paralelo com ExecutorService
	 * 4. Aguarda conclusão de um nível antes de iniciar o próximo
	 *
	 * @param execution WorkflowExecution
	 * @param workflow Workflow
	 * @param virtualIdMap Mapeamento de virtualIdRefs
	 * @throws Exception se erro fatal
	 */
	private void executeStepsInParallel(WorkflowExecution execution, Workflow workflow,
			Map<String, Integer> virtualIdMap) throws Exception {

		// 1. Agrupar steps por níveis de dependência
		Map<Integer, List<WorkflowStep>> levelMap = groupStepsByDependencyLevel(workflow.getSteps());

		log.info("Steps agrupados em {} níveis de dependência", levelMap.size());
		for (Map.Entry<Integer, List<WorkflowStep>> entry : levelMap.entrySet()) {
			log.debug("Nível {}: {} steps (IDs: {})", entry.getKey(), entry.getValue().size(),
				entry.getValue().stream().map(WorkflowStep::getStepId).collect(Collectors.toList()));
		}

		// 2. Criar ExecutorService com thread pool configurável
		Integer maxThreads = workflow.getConfig().getMaxParallelThreads();
		if (maxThreads == null || maxThreads <= 0) {
			maxThreads = 5; // Default: 5 threads
		}

		ExecutorService executorService = Executors.newFixedThreadPool(maxThreads);
		log.info("ThreadPool criado com {} threads", maxThreads);

		try {
			// 3. Executar cada nível sequencialmente (mas steps dentro do nível em paralelo)
			for (int level = 0; level < levelMap.size(); level++) {
				List<WorkflowStep> stepsInLevel = levelMap.get(level);

				if (stepsInLevel == null || stepsInLevel.isEmpty()) {
					continue;
				}

				log.info("=== Executando nível {} - {} steps em paralelo ===", level, stepsInLevel.size());

				// Criar CompletableFutures para todos steps deste nível
				List<CompletableFuture<StepExecution>> futures = new ArrayList<>();

				for (WorkflowStep step : stepsInLevel) {
					// Verificar dependências (não deveria falhar aqui, mas validar mesmo assim)
					if (!areDependenciesSatisfied(step, execution)) {
						log.warn("Dependências não satisfeitas para step {} (nível {}). Marcando como SKIPPED.",
							step.getStepId(), level);

						StepExecution skipped = createSkippedStepExecution(step, virtualIdMap,
							"Dependências não satisfeitas");
						execution.getStepExecutions().add(skipped);
						workflowExecutionRepository.save(execution);
						continue;
					}

					// Criar CompletableFuture para executar step em paralelo
					CompletableFuture<StepExecution> future = CompletableFuture.supplyAsync(() -> {
						return executeStep(step, workflow, virtualIdMap, execution.getExecutionId(), execution.getPhaseIndex(), execution.getPhaseName());
					}, executorService);

					futures.add(future);
				}

				// Aguardar conclusão de todos os steps deste nível
				CompletableFuture<Void> allOf = CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
				allOf.join(); // Bloqueia até todos completarem

				// Coletar resultados
				boolean hasFailures = false;
				for (CompletableFuture<StepExecution> future : futures) {
					StepExecution stepExecution = future.get(); // Já completou (join() acima)
					execution.getStepExecutions().add(stepExecution);

					if (stepExecution.getStatus() == StepStatus.FAILED) {
						hasFailures = true;
						log.error("Step {} falhou: {}", stepExecution.getStepId(),
							stepExecution.getErrorMessage());
					}
				}

				// Salvar progresso após completar nível
				workflowExecutionRepository.save(execution);

				log.info("Nível {} completado: {} steps executados", level, stepsInLevel.size());

				// Verificar stopOnError (parar se algum step falhou neste nível)
				Boolean stopOnError = workflow.getConfig().getStopOnError();
				if (hasFailures && stopOnError != null && stopOnError) {
					log.warn("stopOnError=true e falhas detectadas no nível {} - interrompendo workflow", level);
					break;
				}

				// Delay entre níveis (se configurado)
				// NOTA: Em modo paralelo, delay é aplicado entre níveis, não entre steps individuais
				Integer delay = workflow.getConfig().getDelayBetweenCommands();
				if (delay != null && delay > 0 && level < levelMap.size() - 1) {
					log.debug("Aguardando {}ms antes do próximo nível", delay);
					Thread.sleep(delay);
				}
			}

		} finally {
			// 4. Shutdown do ExecutorService
			log.debug("Encerrando ThreadPool");
			executorService.shutdown();

			try {
				if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
					log.warn("ThreadPool não finalizou em 60s, forçando shutdown");
					executorService.shutdownNow();
				}
			} catch (InterruptedException e) {
				log.error("Interrompido ao aguardar shutdown do ThreadPool", e);
				executorService.shutdownNow();
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Agrupa steps por níveis de dependência.
	 *
	 * Level 0: Steps sem dependências
	 * Level 1: Steps que dependem apenas de Level 0
	 * Level 2: Steps que dependem de Level 0 e/ou Level 1
	 * E assim por diante...
	 *
	 * @param steps Lista de steps
	 * @return Map de nível → lista de steps
	 */
	private Map<Integer, List<WorkflowStep>> groupStepsByDependencyLevel(List<WorkflowStep> steps) {
		Map<Integer, List<WorkflowStep>> levelMap = new LinkedHashMap<>();
		Map<Integer, Integer> stepIdToLevel = new HashMap<>(); // stepId → nível

		// Ordenar steps por stepId (garantir ordem)
		List<WorkflowStep> sortedSteps = new ArrayList<>(steps);
		sortedSteps.sort((a, b) -> a.getStepId().compareTo(b.getStepId()));

		// Calcular nível de cada step
		for (WorkflowStep step : sortedSteps) {
			int level = calculateStepLevel(step, stepIdToLevel);
			stepIdToLevel.put(step.getStepId(), level);

			// Adicionar step ao nível correspondente
			levelMap.computeIfAbsent(level, k -> new ArrayList<>()).add(step);
		}

		return levelMap;
	}

	/**
	 * Calcula o nível de um step baseado em suas dependências.
	 *
	 * @param step Step a calcular
	 * @param stepIdToLevel Mapa de stepId → nível (já calculados)
	 * @return Nível do step (0 se sem dependências)
	 */
	private int calculateStepLevel(WorkflowStep step, Map<Integer, Integer> stepIdToLevel) {
		if (step.getDependsOn() == null || step.getDependsOn().isEmpty()) {
			return 0; // Sem dependências = nível 0
		}

		// Nível = max(níveis das dependências) + 1
		int maxDependencyLevel = -1;

		for (Integer depStepId : step.getDependsOn()) {
			Integer depLevel = stepIdToLevel.get(depStepId);

			if (depLevel == null) {
				// Dependência ainda não calculada - assumir nível 0 (será recalculado se necessário)
				log.warn("Dependência {} do step {} ainda não foi calculada. Assumindo nível 0.",
					depStepId, step.getStepId());
				depLevel = 0;
			}

			maxDependencyLevel = Math.max(maxDependencyLevel, depLevel);
		}

		return maxDependencyLevel + 1;
	}

	/**
	 * Executa steps em paralelo para um agregado específico (CICLO 4 + CICLO 7).
	 *
	 * Similar a executeStepsInParallel(), mas opera sobre AggregateExecution ao invés de WorkflowExecution.
	 *
	 * @param aggExecution AggregateExecution para preencher com resultados
	 * @param workflow Workflow
	 * @param virtualIdMap Mapeamento de virtualIdRefs para este agregado
	 * @param executionId ID do workflow execution (para rastreamento HTTP - CICLO 10)
	 * @param phaseIndex Índice da fase da timeline batch (null se não for timeline)
	 * @param phaseName Nome descritivo da fase da timeline batch (null se não for timeline)
	 * @throws Exception se erro fatal
	 */
	private void executeStepsInParallelForAggregate(
			com.yc.robot.core.domain.workflow.AggregateExecution aggExecution,
			Workflow workflow,
			Map<String, Integer> virtualIdMap,
			String executionId,
			Integer phaseIndex,
			String phaseName) throws Exception {

		// 1. Agrupar steps por níveis de dependência
		Map<Integer, List<WorkflowStep>> levelMap = groupStepsByDependencyLevel(workflow.getSteps());

		// 2. Criar ExecutorService com thread pool configurável
		Integer maxThreads = workflow.getConfig().getMaxParallelThreads();
		if (maxThreads == null || maxThreads <= 0) {
			maxThreads = 5; // Default: 5 threads
		}

		ExecutorService executorService = Executors.newFixedThreadPool(maxThreads);

		try {
			// 3. Executar cada nível sequencialmente (mas steps dentro do nível em paralelo)
			for (int level = 0; level < levelMap.size(); level++) {
				List<WorkflowStep> stepsInLevel = levelMap.get(level);

				if (stepsInLevel == null || stepsInLevel.isEmpty()) {
					continue;
				}

				// Criar CompletableFutures para todos steps deste nível
				List<CompletableFuture<StepExecution>> futures = new ArrayList<>();

				for (WorkflowStep step : stepsInLevel) {
					// Verificar dependências
					if (!areDependenciesSatisfiedForAggregate(step, aggExecution)) {
						StepExecution skipped = createSkippedStepExecution(step, virtualIdMap,
							"Dependências não satisfeitas");
						aggExecution.getStepExecutions().add(skipped);
						continue;
					}

					// Criar CompletableFuture para executar step em paralelo
					CompletableFuture<StepExecution> future = CompletableFuture.supplyAsync(() -> {
						return executeStep(step, workflow, virtualIdMap, executionId, phaseIndex, phaseName);
					}, executorService);

					futures.add(future);
				}

				// Aguardar conclusão de todos os steps deste nível
				CompletableFuture<Void> allOf = CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
				allOf.join();

				// Coletar resultados
				boolean hasFailures = false;
				for (CompletableFuture<StepExecution> future : futures) {
					StepExecution stepExecution = future.get();
					aggExecution.getStepExecutions().add(stepExecution);

					if (stepExecution.getStatus() == StepStatus.FAILED) {
						hasFailures = true;
					}
				}

				// Verificar stopOnError
				Boolean stopOnError = workflow.getConfig().getStopOnError();
				if (hasFailures && stopOnError != null && stopOnError) {
					break;
				}

				// Delay entre níveis
				Integer delay = workflow.getConfig().getDelayBetweenCommands();
				if (delay != null && delay > 0 && level < levelMap.size() - 1) {
					Thread.sleep(delay);
				}
			}

		} finally {
			// Shutdown do ExecutorService
			executorService.shutdown();

			try {
				if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
					executorService.shutdownNow();
				}
			} catch (InterruptedException e) {
				executorService.shutdownNow();
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Executa workflow para múltiplos agregados (CICLO 4).
	 *
	 * Para cada aggregateIndex (0 até aggregateCount-1):
	 * - Cria um mapeamento de virtualIds específico (baseVirtualId + aggregateIndex)
	 * - Executa todos os steps do workflow (sequencial ou paralelo, baseado em config)
	 * - Cria AggregateExecution com resultado
	 * - Adiciona a execution.subExecutions
	 *
	 * CICLO 7: Se parallelExecution=true, executa steps em paralelo dentro de cada agregado
	 *
	 * @param execution WorkflowExecution
	 * @param workflow Workflow
	 * @param baseVirtualIdMap Mapeamento base de virtualIdRefs (primeiro ID de cada ref)
	 * @param aggregateCount Número de agregados a criar
	 * @throws Exception se erro fatal
	 */
	private void executeForMultipleAggregates(WorkflowExecution execution, Workflow workflow,
			Map<String, Integer> baseVirtualIdMap, int aggregateCount) throws Exception {

		log.info("Executando workflow para {} agregados (CICLO 4)", aggregateCount);

		// Inicializar lista de subExecutions
		execution.setSubExecutions(new ArrayList<>());

		// Iterar por cada agregado
		for (int aggregateIndex = 0; aggregateIndex < aggregateCount; aggregateIndex++) {
			log.info(">>> Executando workflow para agregado #{} de {} ===", aggregateIndex + 1, aggregateCount);

			Instant aggStartTime = Instant.now();

			// Criar AggregateExecution
			com.yc.robot.core.domain.workflow.AggregateExecution aggExecution =
				com.yc.robot.core.domain.workflow.AggregateExecution.builder()
					.aggregateIndex(aggregateIndex)
					.baseVirtualId(baseVirtualIdMap.values().stream().findFirst().orElse(0))
					.status(WorkflowStatus.RUNNING)
					.startTime(aggStartTime)
					.stepExecutions(new ArrayList<>())
					.build();

			// Criar mapeamento de virtualIds para este agregado
			// Exemplo: baseVirtualId=10, aggregateIndex=2 → virtualId=12
			Map<String, Integer> aggVirtualIdMap = new HashMap<>();
			for (Map.Entry<String, Integer> entry : baseVirtualIdMap.entrySet()) {
				String ref = entry.getKey();
				Integer baseVirtualId = entry.getValue();
				Integer aggVirtualId = baseVirtualId + aggregateIndex;
				aggVirtualIdMap.put(ref, aggVirtualId);
			}

			log.debug("VirtualIds para agregado #{}: {}", aggregateIndex, aggVirtualIdMap);

			try {
				// CICLO 7: Verificar se deve executar em paralelo
				Boolean parallelExecution = workflow.getConfig().getParallelExecution();

				if (parallelExecution != null && parallelExecution) {
					// Executar steps em paralelo para este agregado
					log.debug("Executando steps em paralelo para agregado #{}", aggregateIndex);
					executeStepsInParallelForAggregate(aggExecution, workflow, aggVirtualIdMap, execution.getExecutionId(), execution.getPhaseIndex(), execution.getPhaseName());
				} else {
					// Executar steps sequencialmente para este agregado (comportamento original)
					for (WorkflowStep step : workflow.getSteps()) {
						// Verificar dependências (apenas dentro deste agregado)
						if (!areDependenciesSatisfiedForAggregate(step, aggExecution)) {
							log.warn("Dependências não satisfeitas para step {} (agregado #{}). Marcando como SKIPPED.",
								step.getStepId(), aggregateIndex);

							StepExecution stepExecution = createSkippedStepExecution(step, aggVirtualIdMap,
								"Dependências não satisfeitas");
							aggExecution.getStepExecutions().add(stepExecution);
							continue;
						}

						// Executar step
						StepExecution stepExecution = executeStep(step, workflow, aggVirtualIdMap, execution.getExecutionId(), execution.getPhaseIndex(), execution.getPhaseName());
						aggExecution.getStepExecutions().add(stepExecution);

						// Verificar falha
						if (stepExecution.getStatus() == StepStatus.FAILED) {
							log.error("Step {} falhou para agregado #{}: {}",
								step.getStepId(), aggregateIndex, stepExecution.getErrorMessage());

							// Parar se stopOnError=true (apenas para este agregado)
							Boolean stopOnError = workflow.getConfig().getStopOnError();
							if (stopOnError != null && stopOnError) {
								log.warn("stopOnError=true - interrompendo workflow para agregado #{}", aggregateIndex);
								break;
							}
						}

						// Delay entre comandos (se configurado)
						Integer delay = workflow.getConfig().getDelayBetweenCommands();
						if (delay != null && delay > 0) {
							Thread.sleep(delay);
						}
					}
				}

				// Determinar status final deste agregado
				Instant aggEndTime = Instant.now();
				aggExecution.setEndTime(aggEndTime);
				aggExecution.setDurationMs(Duration.between(aggStartTime, aggEndTime).toMillis());

				long successCount = aggExecution.getStepExecutions().stream()
					.filter(s -> s.getStatus() == StepStatus.SUCCESS)
					.count();

				long failedCount = aggExecution.getStepExecutions().stream()
					.filter(s -> s.getStatus() == StepStatus.FAILED)
					.count();

				if (failedCount == 0) {
					aggExecution.setStatus(WorkflowStatus.COMPLETED);
					log.info("<<< Agregado #{} COMPLETADO: {} steps executados ===",
						aggregateIndex, successCount);
				} else if (successCount > 0) {
					aggExecution.setStatus(WorkflowStatus.PARTIAL);
					log.warn("<<< Agregado #{} PARCIALMENTE completado: {} sucesso, {} falhas ===",
						aggregateIndex, successCount, failedCount);
				} else {
					aggExecution.setStatus(WorkflowStatus.FAILED);
					aggExecution.setErrorMessage("Todos os steps falharam");
					log.error("<<< Agregado #{} FALHOU: todos os steps falharam ===", aggregateIndex);
				}

			} catch (Exception e) {
				log.error("Erro fatal ao executar agregado #{}: {}", aggregateIndex, e.getMessage(), e);

				Instant aggEndTime = Instant.now();
				aggExecution.setEndTime(aggEndTime);
				aggExecution.setDurationMs(Duration.between(aggStartTime, aggEndTime).toMillis());
				aggExecution.setStatus(WorkflowStatus.FAILED);
				aggExecution.setErrorMessage("Erro fatal: " + e.getMessage());
			}

			// Adicionar AggregateExecution à lista
			execution.getSubExecutions().add(aggExecution);
			workflowExecutionRepository.save(execution);

			log.info("Agregado #{} finalizado: status={}, duration={}ms",
				aggregateIndex, aggExecution.getStatus(), aggExecution.getDurationMs());
		}

		log.info("=== Workflow para {} agregados finalizado ===", aggregateCount);
	}

	/**
	 * Verifica se dependências de um step foram satisfeitas (dentro de um agregado específico).
	 *
	 * @param step Step a verificar
	 * @param aggExecution AggregateExecution atual
	 * @return true se todas dependências completaram com sucesso
	 */
	private boolean areDependenciesSatisfiedForAggregate(WorkflowStep step,
			com.yc.robot.core.domain.workflow.AggregateExecution aggExecution) {

		if (step.getDependsOn() == null || step.getDependsOn().isEmpty()) {
			return true; // Sem dependências
		}

		for (Integer dependsOnStepId : step.getDependsOn()) {
			// Buscar stepExecution com esse stepId (dentro deste agregado)
			StepExecution dependency = aggExecution.getStepExecutions().stream()
				.filter(s -> s.getStepId().equals(dependsOnStepId))
				.findFirst()
				.orElse(null);

			if (dependency == null) {
				log.warn("Dependência não encontrada: stepId={}", dependsOnStepId);
				return false;
			}

			if (dependency.getStatus() != StepStatus.SUCCESS) {
				log.warn("Dependência não completou com sucesso: stepId={}, status={}",
					dependsOnStepId, dependency.getStatus());
				return false;
			}
		}

		return true;
	}

	/**
	 * Determina status final do workflow baseado em stepExecutions (aggregateCount=1).
	 *
	 * @param execution WorkflowExecution
	 */
	private void determineStatusFromSteps(WorkflowExecution execution) {
		long successCount = execution.getStepExecutions().stream()
			.filter(s -> s.getStatus() == StepStatus.SUCCESS)
			.count();

		long failedCount = execution.getStepExecutions().stream()
			.filter(s -> s.getStatus() == StepStatus.FAILED)
			.count();

		if (failedCount == 0) {
			execution.setStatus(WorkflowStatus.COMPLETED);
			log.info("=== Workflow COMPLETADO com sucesso: {} steps executados ===", successCount);
		} else if (successCount > 0) {
			execution.setStatus(WorkflowStatus.PARTIAL);
			log.warn("=== Workflow PARCIALMENTE completado: {} sucesso, {} falhas ===",
				successCount, failedCount);
		} else {
			execution.setStatus(WorkflowStatus.FAILED);
			execution.setErrorMessage("Todos os steps falharam");
			log.error("=== Workflow FALHOU: todos os steps falharam ===");
		}
	}

	/**
	 * Determina status final do workflow baseado em subExecutions (aggregateCount > 1).
	 *
	 * @param execution WorkflowExecution
	 */
	private void determineStatusFromAggregates(WorkflowExecution execution) {
		long completedCount = execution.getSubExecutions().stream()
			.filter(a -> a.getStatus() == WorkflowStatus.COMPLETED)
			.count();

		long failedCount = execution.getSubExecutions().stream()
			.filter(a -> a.getStatus() == WorkflowStatus.FAILED)
			.count();

		long partialCount = execution.getSubExecutions().stream()
			.filter(a -> a.getStatus() == WorkflowStatus.PARTIAL)
			.count();

		int totalAggregates = execution.getSubExecutions().size();

		if (completedCount == totalAggregates) {
			execution.setStatus(WorkflowStatus.COMPLETED);
			log.info("=== Workflow COMPLETADO: {} de {} agregados completados ===",
				completedCount, totalAggregates);
		} else if (failedCount == totalAggregates) {
			execution.setStatus(WorkflowStatus.FAILED);
			execution.setErrorMessage("Todos os agregados falharam");
			log.error("=== Workflow FALHOU: {} de {} agregados falharam ===",
				failedCount, totalAggregates);
		} else {
			execution.setStatus(WorkflowStatus.PARTIAL);
			log.warn("=== Workflow PARCIALMENTE completado: {} completados, {} parciais, {} falhos de {} agregados ===",
				completedCount, partialCount, failedCount, totalAggregates);
		}
	}

	/**
	 * Converte Exception para String (stack trace).
	 *
	 * @param e Exception
	 * @return Stack trace como String
	 */
	private String getStackTraceAsString(Exception e) {
		java.io.StringWriter sw = new java.io.StringWriter();
		java.io.PrintWriter pw = new java.io.PrintWriter(sw);
		e.printStackTrace(pw);
		return sw.toString();
	}
}
