package com.yc.robot.adapter.inbound.rest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.core.domain.metrics.HttpRequestMetric;
import com.yc.robot.core.domain.timeline.PhaseExecution;
import com.yc.robot.core.domain.timeline.TimelineBatchConfig;
import com.yc.robot.core.domain.timeline.TimelineBatchExecution;
import com.yc.robot.core.repository.HttpRequestMetricRepository;
import com.yc.robot.core.service.TimelineBatchExecutor;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * REST Controller para execução e gerenciamento de timelines de batches.
 *
 * Endpoints:
 * - POST /workflows/batch/execute-timeline: Dispara timeline de batches
 * - GET /workflows/batch/timeline/{timelineId}: Consulta status e métricas
 * - GET /workflows/batch/timeline: Lista todas timelines
 * - DELETE /workflows/batch/timeline/{timelineId}: Cancela timeline em execução
 *
 * Exemplo de uso:
 * POST /workflows/batch/execute-timeline
 * Body: {
 *   "timelineName": "teste-carga-faseada",
 *   "config": {
 *     "phases": [
 *       {
 *         "phaseName": "Fase 1 - Carga Leve",
 *         "startAfterMinutes": 0,
 *         "durationMinutes": 2,
 *         "scenarios": [
 *           {
 *             "scenarioName": "fluxo-completo",
 *             "count": 10,
 *             "workflow": {
 *               "workflowName": "fluxo-completo",
 *               "tenantId": "...",
 *               "config": {"executionMode": "direct"},
 *               "steps": [...]
 *             }
 *           }
 *         ]
 *       },
 *       {
 *         "phaseName": "Fase 2 - Carga Maestro",
 *         "startAfterMinutes": 2,
 *         "durationMinutes": 3,
 *         "scenarios": [
 *           {
 *             "scenarioName": "maestro-flows",
 *             "count": 20,
 *             "workflow": {
 *               "workflowName": "maestro-flows",
 *               "tenantId": "...",
 *               "tenantPid": "...",
 *               "config": {"executionMode": "maestro"},
 *               "steps": [...]
 *             }
 *           }
 *         ]
 *       }
 *     ],
 *     "randomizeOrder": true,
 *     "distributionStrategy": "uniform"
 *   }
 * }
 *
 * Resposta (HTTP 202 Accepted):
 * {
 *   "timelineId": "uuid",
 *   "timelineName": "teste-carga-faseada",
 *   "status": "PENDING",
 *   "totalPhases": 2,
 *   "totalWorkflowsPlanned": 30,
 *   "estimatedDurationMinutes": 5,
 *   "message": "Timeline submetida. Acesse /dashboard/timeline.html?timelineId={uuid} para monitorar."
 * }
 *
 * CICLO 11 - Timeline Batch Executor
 */
@Slf4j
@RestController
@RequestMapping("/workflows/batch")
@RequiredArgsConstructor
public class TimelineController {

	private final TimelineBatchExecutor timelineExecutor;
	private final HttpRequestMetricRepository httpRequestMetricRepository;
	private final com.yc.robot.core.service.ExternalMetricsCleanerService externalMetricsCleaner;

	/**
	 * Dispara execução de timeline de batches.
	 *
	 * POST /workflows/batch/execute-timeline
	 *
	 * Body esperado:
	 * {
	 *   "timelineName": "nome-opcional",
	 *   "config": {
	 *     "phases": [
	 *       {
	 *         "phaseName": "...",
	 *         "startAfterMinutes": 0,
	 *         "durationMinutes": 5,
	 *         "scenarios": [...]
	 *       }
	 *     ],
	 *     "randomizeOrder": true,
	 *     "distributionStrategy": "uniform"
	 *   }
	 * }
	 *
	 * @param request Body com timelineName e config
	 * @return HTTP 202 Accepted com timelineId
	 */
	@PostMapping("/execute-timeline")
	public ResponseEntity<Map<String, Object>> executeTimeline(@RequestBody Map<String, Object> request) {
		try {
			log.info("POST /workflows/batch/execute-timeline - request recebido");

			// 1. Extrair timelineName e config
			String timelineName = (String) request.get("timelineName");

			@SuppressWarnings("unchecked")
			Map<String, Object> configMap = (Map<String, Object>) request.get("config");

			if (configMap == null) {
				Map<String, Object> error = Map.of(
						"error", "Campo 'config' é obrigatório",
						"exemplo", Map.of(
								"timelineName", "teste-timeline",
								"config", Map.of(
										"phases", "[ {...} ]"
								)
						)
				);
				return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
			}

			// 2. Parsear config (TimelineBatchConfig)
			TimelineBatchConfig config = parseConfig(configMap);
			// 2.1. Limpar métricas externas ANTES de executar timeline
			try {
				log.info("Limpando métricas externas antes da execução...");
				externalMetricsCleaner.clearExternalMetrics();
			} catch (Exception e) {
				log.error("Falha ao limpar métricas externas: {}", e.getMessage(), e);
				Map<String, Object> error = Map.of(
						"error", "Falha ao limpar métricas externas: " + e.getMessage(),
						"hint", "Verifique permissões dos arquivos de métricas dos serviços externos"
				);
				return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
			}

			// 3. Executar timeline
			TimelineBatchExecution execution = timelineExecutor.execute(config, timelineName);

			// 4. Calcular duração estimada (soma de durationMinutes de todas fases)
			// Como startAfterMinutes agora é String (formato "m" ou "m:s"), precisamos parsear
			int estimatedDurationMinutes = config.getPhases().stream()
					.mapToInt(p -> {
						// Parsear startAfterMinutes para minutos
						int startMinutes = parseStartAfterToMinutes(p.getStartAfterMinutes());
						return startMinutes + p.getDurationMinutes();
					})
					.max()
					.orElse(0);

			// 5. Retornar resumo
			Map<String, Object> response = new LinkedHashMap<>();
			response.put("timelineId", execution.getTimelineId());
			response.put("timelineName", execution.getTimelineName());
			response.put("status", execution.getStatus().toString());
			response.put("totalPhases", execution.getTotalPhases());
			response.put("totalWorkflowsPlanned", execution.getTotalWorkflows());
			response.put("estimatedDurationMinutes", estimatedDurationMinutes);
			response.put("message", "Timeline submetida. Acesse /dashboard/timeline.html?timelineId=" +
					execution.getTimelineId() + " para monitorar.");

			log.info("Timeline disparada: timelineId={}, totalPhases={}, totalWorkflows={}",
					execution.getTimelineId(), execution.getTotalPhases(), execution.getTotalWorkflows());

			return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);

		} catch (IllegalArgumentException e) {
			log.error("Erro de validação na timeline: {}", e.getMessage());
			Map<String, Object> error = Map.of("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);

		} catch (Exception e) {
			log.error("Erro ao executar timeline", e);
			Map<String, Object> error = Map.of(
					"error", e.getMessage(),
					"type", e.getClass().getSimpleName()
			);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Consulta status e métricas de timeline.
	 *
	 * GET /workflows/batch/timeline/{timelineId}
	 *
	 * @param timelineId ID da timeline
	 * @return HTTP 200 com TimelineBatchExecution completo
	 */
	@GetMapping("/timeline/{timelineId}")
	public ResponseEntity<Map<String, Object>> getTimeline(@PathVariable String timelineId) {
		try {
			log.info("GET /workflows/batch/timeline/{}", timelineId);

			TimelineBatchExecution execution = timelineExecutor.getStatus(timelineId);

			if (execution == null) {
				Map<String, Object> error = Map.of(
						"error", "Timeline não encontrada: " + timelineId,
						"timelineId", timelineId
				);
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
			}

			// Construir resposta (evitar exposição direta do domain object)
			Map<String, Object> response = new LinkedHashMap<>();
			response.put("timelineId", execution.getTimelineId());
			response.put("timelineName", execution.getTimelineName());
			response.put("status", execution.getStatus());
			response.put("startTime", execution.getStartTime());
			response.put("endTime", execution.getEndTime());
			response.put("durationMs", execution.getDurationMs());
			response.put("currentPhaseIndex", execution.getCurrentPhaseIndex());
			response.put("currentPhase", execution.getCurrentPhase());
			response.put("phases", execution.getPhases());
			response.put("totalPhases", execution.getTotalPhases());
			response.put("totalWorkflows", execution.getTotalWorkflows());
			response.put("completedWorkflows", execution.getCompletedWorkflows());
			response.put("failedWorkflows", execution.getFailedWorkflows());
			response.put("successRate", execution.getSuccessRate());
			response.put("progress", execution.getProgress());
			response.put("errorMessage", execution.getErrorMessage());

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar timeline: timelineId={}", timelineId, e);
			Map<String, Object> error = Map.of(
					"error", e.getMessage(),
					"type", e.getClass().getSimpleName()
			);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Lista todas as timelines executadas.
	 *
	 * GET /workflows/batch/timeline
	 *
	 * @return HTTP 200 com lista de timelines (resumo)
	 */
	@GetMapping("/timeline")
	public ResponseEntity<List<Map<String, Object>>> listTimelines() {
		try {
			log.info("GET /workflows/batch/timeline - listando todas timelines");

			List<TimelineBatchExecution> executions = timelineExecutor.listAll();

			// Converter para resumo (não retornar config completo nem todas fases)
			List<Map<String, Object>> summary = executions.stream()
					.map(exec -> {
						Map<String, Object> item = new LinkedHashMap<>();
						item.put("timelineId", exec.getTimelineId());
						item.put("timelineName", exec.getTimelineName());
						item.put("status", exec.getStatus());
						item.put("totalPhases", exec.getTotalPhases());
						item.put("totalWorkflows", exec.getTotalWorkflows());
						item.put("completedWorkflows", exec.getCompletedWorkflows());
						item.put("failedWorkflows", exec.getFailedWorkflows());
						item.put("successRate", exec.getSuccessRate());
						item.put("progress", exec.getProgress());
						item.put("startTime", exec.getStartTime());
						item.put("endTime", exec.getEndTime());
						item.put("durationMs", exec.getDurationMs());
						return item;
					})
					.toList();

			log.info("Listagem de timelines retornada: {} timelines", summary.size());
			return ResponseEntity.ok(summary);

		} catch (Exception e) {
			log.error("Erro ao listar timelines", e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(List.of());
		}
	}

	/**
	 * Cancela timeline em execução.
	 *
	 * DELETE /workflows/batch/timeline/{timelineId}
	 *
	 * @param timelineId ID da timeline a cancelar
	 * @return HTTP 200 com confirmação ou HTTP 404 se não encontrada
	 */
	@DeleteMapping("/timeline/{timelineId}")
	public ResponseEntity<Map<String, Object>> cancelTimeline(@PathVariable String timelineId) {
		try {
			log.info("DELETE /workflows/batch/timeline/{} - cancelando timeline", timelineId);

			boolean cancelled = timelineExecutor.cancel(timelineId);

			if (!cancelled) {
				Map<String, Object> error = Map.of(
						"error", "Timeline não encontrada ou já finalizada: " + timelineId,
						"timelineId", timelineId
				);
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
			}

			Map<String, Object> response = Map.of(
					"timelineId", timelineId,
					"status", "CANCELLED",
					"message", "Timeline cancelada com sucesso"
			);

			log.info("Timeline cancelada: timelineId={}", timelineId);
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao cancelar timeline: timelineId={}", timelineId, e);
			Map<String, Object> error = Map.of(
					"error", e.getMessage(),
					"type", e.getClass().getSimpleName()
			);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca requisições HTTP de uma timeline ou fase específica.
	 *
	 * GET /workflows/batch/timeline/{timelineId}/http-requests?phaseIndex=0
	 *
	 * Retorna lista de requisições HTTP executadas durante:
	 * - Timeline inteira (se phaseIndex não fornecido)
	 * - Fase específica (se phaseIndex fornecido)
	 *
	 * Útil para dashboard visualizar fluxo de requisições:
	 * - exp-robot → persistence-crs (comandos CQRS)
	 * - exp-robot → persistence-q (consultas read model)
	 * - exp-robot → maestro (workflows orquestrados)
	 *
	 * @param timelineId ID da timeline
	 * @param phaseIndex (Opcional) Índice da fase (0-based)
	 * @return HTTP 200 com lista de métricas HTTP
	 */
	@GetMapping("/timeline/{timelineId}/http-requests")
	public ResponseEntity<List<Map<String, Object>>> getHttpRequests(
			@PathVariable String timelineId,
			@org.springframework.web.bind.annotation.RequestParam(required = false) Integer phaseIndex) {
		try {
			log.info("GET /workflows/batch/timeline/{}/http-requests?phaseIndex={}", timelineId, phaseIndex);

			// 1. Buscar timeline
			TimelineBatchExecution execution = timelineExecutor.getStatus(timelineId);

			if (execution == null) {
				Map<String, Object> error = Map.of(
						"error", "Timeline não encontrada: " + timelineId,
						"timelineId", timelineId
				);
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(List.of(error));
			}

			// 2. Determinar período de tempo a filtrar
			java.time.Instant startTime;
			java.time.Instant endTime;

			if (phaseIndex != null) {
				// Filtrar apenas por fase específica
				if (phaseIndex < 0 || phaseIndex >= execution.getPhases().size()) {
					Map<String, Object> error = Map.of(
							"error", "phaseIndex inválido: " + phaseIndex,
							"validRange", "0 a " + (execution.getPhases().size() - 1)
					);
					return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(List.of(error));
				}

				PhaseExecution phase = execution.getPhases().get(phaseIndex);
				startTime = phase.getActualStartTime();
				endTime = phase.getEndTime() != null ? phase.getEndTime() : java.time.Instant.now();

			} else {
				// Filtrar por timeline inteira
				startTime = execution.getStartTime();
				endTime = execution.getEndTime() != null ? execution.getEndTime() : java.time.Instant.now();
			}

			// 3. Buscar métricas HTTP no período
			List<HttpRequestMetric> metrics = httpRequestMetricRepository.findByRequestTimeBetween(startTime, endTime);

			// 4. Converter para JSON (evitar exposição direta do domain object)
			List<Map<String, Object>> response = metrics.stream()
					.map(metric -> {
						Map<String, Object> item = new LinkedHashMap<>();
						item.put("requestTime", metric.getRequestTime());
						item.put("serviceType", metric.getServiceType());
						item.put("httpMethod", metric.getHttpMethod());
						item.put("requestUrl", metric.getRequestUrl());
						item.put("httpStatusCode", metric.getHttpStatusCode());
						item.put("durationMs", metric.getDurationMs());
						item.put("executionId", metric.getExecutionId());
						item.put("stepId", metric.getStepId());
						item.put("commandName", metric.getCommandName());
						item.put("boundedContext", metric.getBoundedContext());
						item.put("aggregateName", metric.getAggregateName());
						item.put("resultType", metric.getResultType());
						item.put("phaseIndex", metric.getPhaseIndex());
						item.put("phaseName", metric.getPhaseName());
						return item;
					})
					.toList();

			log.info("Retornando {} requisições HTTP para timelineId={}, phaseIndex={}",
					response.size(), timelineId, phaseIndex);

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao buscar HTTP requests: timelineId={}, phaseIndex={}", timelineId, phaseIndex, e);
			Map<String, Object> error = Map.of(
					"error", e.getMessage(),
					"type", e.getClass().getSimpleName()
			);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(List.of(error));
		}
	}

	/**
	 * Converte startAfterMinutes (String formato "m" ou "m:s") para minutos inteiros.
	 *
	 * @param startAfter String no formato "m" ou "m:s"
	 * @return Minutos inteiros (arredonda segundos para cima)
	 */
	private int parseStartAfterToMinutes(String startAfter) {
		if (startAfter == null || startAfter.isBlank()) {
			return 0;
		}

		try {
			// Formato "m:s" (ex: "1:30" = 1.5 min → arredonda para 2)
			if (startAfter.contains(":")) {
				String[] parts = startAfter.split(":");
				int minutes = Integer.parseInt(parts[0].trim());
				int seconds = Integer.parseInt(parts[1].trim());
				// Arredondar para cima se houver segundos
				return minutes + (seconds > 0 ? 1 : 0);
			}

			// Formato simples "m"
			return Integer.parseInt(startAfter.trim());

		} catch (NumberFormatException e) {
			log.warn("Formato inválido para startAfterMinutes: '{}', usando 0", startAfter);
			return 0;
		}
	}

	/**
	 * Parseia Map → TimelineBatchConfig.
	 *
	 * Estrutura esperada:
	 * {
	 *   "phases": [
	 *     {
	 *       "phaseName": "...",
	 *       "startAfterMinutes": 0,
	 *       "durationMinutes": 5,
	 *       "scenarios": [...]
	 *     }
	 *   ],
	 *   "randomizeOrder": true,
	 *   "distributionStrategy": "uniform"
	 * }
	 *
	 * @param configMap Map com configuração
	 * @return TimelineBatchConfig parseado
	 */
	private TimelineBatchConfig parseConfig(Map<String, Object> configMap) {
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> phasesMap = (List<Map<String, Object>>) configMap.get("phases");

		Boolean randomizeOrder = configMap.containsKey("randomizeOrder")
				? (Boolean) configMap.get("randomizeOrder")
				: true;

		String distributionStrategy = configMap.containsKey("distributionStrategy")
				? (String) configMap.get("distributionStrategy")
				: "uniform";

		// Parsear phases
		List<com.yc.robot.core.domain.timeline.TimelinePhase> phases = phasesMap.stream()
				.map(this::parsePhase)
				.toList();

		return com.yc.robot.core.domain.timeline.TimelineBatchConfig.builder()
				.phases(phases)
				.randomizeOrder(randomizeOrder)
				.distributionStrategy(distributionStrategy)
				.build();
	}

	/**
	 * Parseia Map → TimelinePhase.
	 *
	 * @param phaseMap Map com fase
	 * @return TimelinePhase parseado
	 */
	private com.yc.robot.core.domain.timeline.TimelinePhase parsePhase(Map<String, Object> phaseMap) {
		String phaseName = (String) phaseMap.get("phaseName");

		// startAfterMinutes pode ser String ou Integer (converter para String)
		Object startAfterObj = phaseMap.get("startAfterMinutes");
		String startAfterMinutes = startAfterObj != null ? startAfterObj.toString() : "0";

		Integer durationMinutes = (Integer) phaseMap.get("durationMinutes");

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> scenariosMap = (List<Map<String, Object>>) phaseMap.get("scenarios");

		// Parsear scenarios (reutilizar lógica de WorkflowBatchController)
		List<com.yc.robot.core.domain.batch.WorkflowScenario> scenarios = scenariosMap.stream()
				.map(this::parseScenario)
				.toList();

		return com.yc.robot.core.domain.timeline.TimelinePhase.builder()
				.phaseName(phaseName)
				.startAfterMinutes(startAfterMinutes)
				.durationMinutes(durationMinutes)
				.scenarios(scenarios)
				.build();
	}

	/**
	 * Parseia Map → WorkflowScenario.
	 *
	 * Reutiliza lógica de WorkflowBatchController.
	 *
	 * @param scenarioMap Map com scenario
	 * @return WorkflowScenario parseado
	 */
	private com.yc.robot.core.domain.batch.WorkflowScenario parseScenario(Map<String, Object> scenarioMap) {
		String scenarioName = (String) scenarioMap.get("scenarioName");
		Integer count = (Integer) scenarioMap.get("count");

		@SuppressWarnings("unchecked")
		Map<String, Object> workflowMap = (Map<String, Object>) scenarioMap.get("workflow");

		// Parsear workflow (reutilizar lógica de WorkflowBatchController)
		com.yc.robot.core.domain.workflow.Workflow workflow = parseWorkflow(workflowMap);

		return com.yc.robot.core.domain.batch.WorkflowScenario.builder()
				.scenarioName(scenarioName)
				.count(count)
				.workflow(workflow)
				.build();
	}

	/**
	 * Parseia Map → Workflow.
	 *
	 * NOTA: Código duplicado de WorkflowBatchController.
	 * Futuro (refatorar): Mover para WorkflowParser service.
	 *
	 * @param workflowMap Map com workflow
	 * @return Workflow parseado
	 */
	private com.yc.robot.core.domain.workflow.Workflow parseWorkflow(Map<String, Object> workflowMap) {
		String workflowName = (String) workflowMap.get("workflowName");
		String description = (String) workflowMap.get("description");
		String tenantId = (String) workflowMap.get("tenantId");
		String tenantPid = (String) workflowMap.get("tenantPid");

		@SuppressWarnings("unchecked")
		Map<String, Object> configMap = (Map<String, Object>) workflowMap.get("config");

		@SuppressWarnings("unchecked")
		Map<String, Object> overridesMap = (Map<String, Object>) workflowMap.get("overrides");

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> stepsMap = (List<Map<String, Object>>) workflowMap.get("steps");

		// Parsear config
		com.yc.robot.core.domain.workflow.WorkflowConfig config = null;
		if (configMap != null) {
			config = com.yc.robot.core.domain.workflow.WorkflowConfig.builder()
					.stopOnError(configMap.containsKey("stopOnError") ? (Boolean) configMap.get("stopOnError") : true)
					.delayBetweenCommands(configMap.containsKey("delayBetweenCommands") ? (Integer) configMap.get("delayBetweenCommands") : 0)
					.parallelExecution(configMap.containsKey("parallelExecution") ? (Boolean) configMap.get("parallelExecution") : false)
					.maxParallelThreads(configMap.containsKey("maxParallelThreads") ? (Integer) configMap.get("maxParallelThreads") : 5)
					.collectMetrics(configMap.containsKey("collectMetrics") ? (Boolean) configMap.get("collectMetrics") : true)
					.executionMode(configMap.containsKey("executionMode") ? (String) configMap.get("executionMode") : "direct")
					.build();
		}

		// Parsear steps
		List<com.yc.robot.core.domain.workflow.WorkflowStep> steps = stepsMap.stream()
				.map(this::parseStep)
				.toList();

		return com.yc.robot.core.domain.workflow.Workflow.builder()
				.workflowName(workflowName)
				.description(description)
				.tenantId(tenantId)
				.tenantPid(tenantPid)
				.config(config)
				.overrides(overridesMap)
				.steps(steps)
				.build();
	}

	/**
	 * Parseia Map → WorkflowStep.
	 *
	 * @param stepMap Map com step
	 * @return WorkflowStep parseado
	 */
	private com.yc.robot.core.domain.workflow.WorkflowStep parseStep(Map<String, Object> stepMap) {
		Integer stepId = (Integer) stepMap.get("stepId");
		String stepType = (String) stepMap.get("stepType");  // Novo campo
		String commandName = (String) stepMap.get("commandName");
		String entityName = (String) stepMap.get("entityName");  // Novo campo
		String virtualIdRef = (String) stepMap.get("virtualIdRef");
		String mode = (String) stepMap.get("mode");
		String description = (String) stepMap.get("description");
		String aggregateState = (String) stepMap.get("aggregateState");

		@SuppressWarnings("unchecked")
		Map<String, Object> payload = (Map<String, Object>) stepMap.get("payload");

		@SuppressWarnings("unchecked")
		List<Integer> dependsOn = (List<Integer>) stepMap.get("dependsOn");

		@SuppressWarnings("unchecked")
		List<String> expectedStatus = (List<String>) stepMap.get("expectedStatus");

		return com.yc.robot.core.domain.workflow.WorkflowStep.builder()
				.stepId(stepId)
				.stepType(stepType)  // Novo campo
				.commandName(commandName)
				.entityName(entityName)  // Novo campo
				.virtualIdRef(virtualIdRef)
				.mode(mode)
				.payload(payload)
				.dependsOn(dependsOn)
				.description(description)
				.expectedStatus(expectedStatus)
				.aggregateState(aggregateState)
				.build();
	}
}
