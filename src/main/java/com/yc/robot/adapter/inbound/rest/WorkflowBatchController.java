package com.yc.robot.adapter.inbound.rest;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.core.domain.batch.BatchMetrics;
import com.yc.robot.core.domain.batch.WorkflowBatchConfig;
import com.yc.robot.core.domain.batch.WorkflowBatchExecution;
import com.yc.robot.core.service.WorkflowBatchExecutor;

import lombok.RequiredArgsConstructor;

/**
 * Controller REST para execução em batch de workflows.
 *
 * Endpoints:
 * - POST /workflows/batch/execute: Dispara batch de workflows
 * - GET /workflows/batch/{batchId}: Consulta status e métricas de batch
 *
 * Exemplo de uso:
 * POST /workflows/batch/execute
 * Body: {
 *   "batchName": "teste-carga-10min",
 *   "config": {
 *     "durationMinutes": 10,
 *     "scenarios": [
 *       {
 *         "scenarioName": "fluxo-completo",
 *         "count": 30,
 *         "workflow": {
 *           "workflowName": "fluxo-completo",
 *           "tenantId": "...",
 *           "steps": [...]
 *         }
 *       },
 *       {
 *         "scenarioName": "cancelar",
 *         "count": 10,
 *         "workflow": {
 *           "workflowName": "cancelar",
 *           "tenantId": "...",
 *           "steps": [...]
 *         }
 *       }
 *     ],
 *     "randomizeOrder": true
 *   }
 * }
 *
 * Resposta (HTTP 202 Accepted):
 * {
 *   "batchId": "uuid",
 *   "batchName": "teste-carga-10min",
 *   "status": "PENDING",
 *   "totalWorkflowsPlanned": 40,
 *   "calculatedDelayMs": 15000,
 *   "message": "Batch submetido para execução. Use GET /workflows/batch/{batchId} para monitorar."
 * }
 *
 * CICLO 9 - Batch Workflow Executor
 */
@RestController
@RequestMapping("/workflows/batch")
@RequiredArgsConstructor
public class WorkflowBatchController {

    private static final Logger log = LoggerFactory.getLogger(WorkflowBatchController.class);

    private final WorkflowBatchExecutor batchExecutor;

    /**
     * Dispara execução em batch de workflows.
     *
     * Body esperado:
     * {
     *   "batchName": "nome-opcional",
     *   "config": {
     *     "durationMinutes": 10,
     *     "scenarios": [
     *       {
     *         "scenarioName": "fluxo-completo",
     *         "count": 10,
     *         "workflow": {...}
     *       }
     *     ],
     *     "randomizeOrder": true,
     *     "waitForCompletion": false
     *   }
     * }
     *
     * @param request Body com batchName e config
     * @return HTTP 202 Accepted com batchId
     */
    @PostMapping("/execute")
    public ResponseEntity<Map<String, Object>> executeBatch(@RequestBody Map<String, Object> request) {
        try {
            log.info("POST /workflows/batch/execute - request recebido");

            // 1. Extrair batchName e config
            String batchName = (String) request.get("batchName");

            @SuppressWarnings("unchecked")
            Map<String, Object> configMap = (Map<String, Object>) request.get("config");

            if (configMap == null) {
                Map<String, Object> error = Map.of(
                        "error", "Campo 'config' é obrigatório",
                        "exemplo", Map.of(
                                "batchName", "teste-carga",
                                "config", Map.of(
                                        "durationMinutes", 10,
                                        "scenarios", "[ {...} ]"
                                )
                        )
                );
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
            }

            // 2. Parsear config (WorkflowBatchConfig)
            WorkflowBatchConfig config = parseConfig(configMap);

            // 3. Executar batch
            WorkflowBatchExecution execution = batchExecutor.execute(config, batchName);

            // 4. Retornar resumo
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("batchId", execution.getBatchId());
            response.put("batchName", execution.getBatchName());
            response.put("status", execution.getStatus().toString());
            response.put("totalWorkflowsPlanned", execution.getTotalWorkflowsPlanned());
            response.put("calculatedDelayMs", execution.getCalculatedDelayMs());
            response.put("message", "Batch submetido para execução. Use GET /workflows/batch/" + execution.getBatchId() + " para monitorar.");

            log.info("Batch disparado: batchId={}, totalWorkflows={}, delayMs={}",
                    execution.getBatchId(), execution.getTotalWorkflowsPlanned(), execution.getCalculatedDelayMs());

            return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);

        } catch (IllegalArgumentException e) {
            log.error("Erro de validação no batch: {}", e.getMessage());
            Map<String, Object> error = Map.of("error", e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);

        } catch (Exception e) {
            log.error("Erro ao executar batch", e);
            Map<String, Object> error = Map.of(
                    "error", e.getMessage(),
                    "type", e.getClass().getSimpleName()
            );
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
        }
    }

    /**
     * Consulta status e métricas de batch.
     *
     * NOTA: Como WorkflowBatchExecution não tem repositório próprio ainda,
     * este endpoint retorna apenas informações básicas.
     *
     * Futuro (CICLO 10): Adicionar WorkflowBatchExecutionRepository para persistir execuções.
     *
     * @param batchId ID do batch
     * @return HTTP 200 com status e métricas
     */
    @GetMapping("/{batchId}")
    public ResponseEntity<Map<String, Object>> getBatchStatus(@PathVariable String batchId) {
        try {
            log.info("GET /workflows/batch/{} - consultando status", batchId);

            // TODO CICLO 10: Buscar do repositório
            // Por enquanto, retorna mensagem informativa
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("batchId", batchId);
            response.put("message", "Repositório de batch executions não implementado ainda (CICLO 10)");
            response.put("workaround", "Use GET /workflows/executions para listar workflows individuais");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("Erro ao consultar batch: batchId={}", batchId, e);
            Map<String, Object> error = Map.of(
                    "error", e.getMessage(),
                    "type", e.getClass().getSimpleName()
            );
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
        }
    }

    /**
     * Parseia Map → WorkflowBatchConfig.
     *
     * Estrutura esperada:
     * {
     *   "durationMinutes": 10,
     *   "scenarios": [
     *     {
     *       "scenarioName": "...",
     *       "count": 10,
     *       "workflow": {...}
     *     }
     *   ],
     *   "randomizeOrder": true,
     *   "waitForCompletion": false
     * }
     *
     * @param configMap Map com configuração
     * @return WorkflowBatchConfig parseado
     */
    private WorkflowBatchConfig parseConfig(Map<String, Object> configMap) {
        Integer durationMinutes = (Integer) configMap.get("durationMinutes");

        @SuppressWarnings("unchecked")
        java.util.List<Map<String, Object>> scenariosMap =
                (java.util.List<Map<String, Object>>) configMap.get("scenarios");

        Boolean randomizeOrder = configMap.containsKey("randomizeOrder")
                ? (Boolean) configMap.get("randomizeOrder")
                : true;

        Boolean waitForCompletion = configMap.containsKey("waitForCompletion")
                ? (Boolean) configMap.get("waitForCompletion")
                : false;

        String distributionStrategy = configMap.containsKey("distributionStrategy")
                ? (String) configMap.get("distributionStrategy")
                : "uniform";

        // Parsear scenarios
        java.util.List<com.yc.robot.core.domain.batch.WorkflowScenario> scenarios =
                scenariosMap.stream()
                        .map(this::parseScenario)
                        .collect(java.util.stream.Collectors.toList());

        return com.yc.robot.core.domain.batch.WorkflowBatchConfig.builder()
                .durationMinutes(durationMinutes)
                .scenarios(scenarios)
                .randomizeOrder(randomizeOrder)
                .waitForCompletion(waitForCompletion)
                .distributionStrategy(distributionStrategy)
                .build();
    }

    /**
     * Parseia Map → WorkflowScenario.
     *
     * @param scenarioMap Map com scenario
     * @return WorkflowScenario parseado
     */
    private com.yc.robot.core.domain.batch.WorkflowScenario parseScenario(Map<String, Object> scenarioMap) {
        String scenarioName = (String) scenarioMap.get("scenarioName");
        Integer count = (Integer) scenarioMap.get("count");

        @SuppressWarnings("unchecked")
        Map<String, Object> workflowMap = (Map<String, Object>) scenarioMap.get("workflow");

        // Parsear workflow (reutilizar lógica de WorkflowController)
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
     * NOTA: Código duplicado de WorkflowController.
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
        java.util.List<Map<String, Object>> stepsMap =
                (java.util.List<Map<String, Object>>) workflowMap.get("steps");

        // Parsear config
        com.yc.robot.core.domain.workflow.WorkflowConfig config = null;
        if (configMap != null) {
            config = com.yc.robot.core.domain.workflow.WorkflowConfig.builder()
                    .stopOnError(configMap.containsKey("stopOnError") ? (Boolean) configMap.get("stopOnError") : true)
                    .delayBetweenCommands(configMap.containsKey("delayBetweenCommands") ? (Integer) configMap.get("delayBetweenCommands") : 0)
                    .parallelExecution(configMap.containsKey("parallelExecution") ? (Boolean) configMap.get("parallelExecution") : false)
                    .maxParallelThreads(configMap.containsKey("maxParallelThreads") ? (Integer) configMap.get("maxParallelThreads") : 5)
                    .collectMetrics(configMap.containsKey("collectMetrics") ? (Boolean) configMap.get("collectMetrics") : true)
                    .build();
        }

        // Parsear steps
        java.util.List<com.yc.robot.core.domain.workflow.WorkflowStep> steps =
                stepsMap.stream()
                        .map(this::parseStep)
                        .collect(java.util.stream.Collectors.toList());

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

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) stepMap.get("payload");

        @SuppressWarnings("unchecked")
        java.util.List<Integer> dependsOn = (java.util.List<Integer>) stepMap.get("dependsOn");

        @SuppressWarnings("unchecked")
        java.util.List<String> expectedStatus = (java.util.List<String>) stepMap.get("expectedStatus");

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
                .build();
    }
}
