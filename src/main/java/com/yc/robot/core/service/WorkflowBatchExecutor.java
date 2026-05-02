package com.yc.robot.core.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.yc.robot.core.domain.batch.BatchMetrics;
import com.yc.robot.core.domain.batch.BatchStatus;
import com.yc.robot.core.domain.batch.WorkflowBatchConfig;
import com.yc.robot.core.domain.batch.WorkflowBatchExecution;
import com.yc.robot.core.domain.batch.WorkflowScenario;
import com.yc.robot.core.domain.workflow.Workflow;
import com.yc.robot.core.domain.workflow.WorkflowExecution;
import com.yc.robot.core.domain.workflow.WorkflowStatus;
import com.yc.robot.core.domain.workflow.WorkflowStep;
import com.yc.robot.core.repository.WorkflowExecutionRepository;

import lombok.RequiredArgsConstructor;

/**
 * Executor de workflows em batch.
 *
 * Responsabilidades:
 * - Calcular delay entre execuções baseado em duração e total de workflows
 * - Criar virtualIdRef único para cada execução ({original}_batch_{instance})
 * - Disparar workflows com delay calculado (distribuição uniforme)
 * - Suportar randomização de ordem de execução
 * - Calcular métricas agregadas (taxa de sucesso, duração média, etc.)
 *
 * Exemplo de uso:
 * WorkflowBatchConfig config = WorkflowBatchConfig.builder()
 *   .durationMinutes(10)
 *   .scenarios(List.of(
 *     WorkflowScenario.builder().scenarioName("fluxo-completo").count(10).workflow(...).build()
 *   ))
 *   .build();
 *
 * WorkflowBatchExecution execution = batchExecutor.execute(config);
 *
 * CICLO 9 - Batch Workflow Executor
 */
@Service
@RequiredArgsConstructor
public class WorkflowBatchExecutor {

    private static final Logger log = LoggerFactory.getLogger(WorkflowBatchExecutor.class);

    private final WorkflowExecutor workflowExecutor;
    private final WorkflowExecutionRepository workflowExecutionRepository;

    /**
     * Executa batch de workflows de forma assíncrona (sem phaseIndex - para batches standalone).
     *
     * @param config Configuração do batch
     * @param batchName Nome identificador do batch (opcional)
     * @return WorkflowBatchExecution (status=PENDING, depois muda para RUNNING/COMPLETED)
     */
    public WorkflowBatchExecution execute(WorkflowBatchConfig config, String batchName) {
        return execute(config, batchName, null, null);
    }

    /**
     * Executa batch de workflows de forma assíncrona (apenas com phaseIndex - para backward compatibility).
     *
     * @param config Configuração do batch
     * @param batchName Nome identificador do batch (opcional)
     * @param phaseIndex Índice da fase da timeline (0, 1, 2, ...), null se não for timeline
     * @return WorkflowBatchExecution (status=PENDING, depois muda para RUNNING/COMPLETED)
     */
    public WorkflowBatchExecution execute(WorkflowBatchConfig config, String batchName, Integer phaseIndex) {
        return execute(config, batchName, phaseIndex, null);
    }

    /**
     * Executa batch de workflows de forma assíncrona.
     *
     * Passos:
     * 1. Calcula total de workflows e delay entre execuções
     * 2. Cria WorkflowBatchExecution (status=PENDING)
     * 3. Dispara execução assíncrona via CompletableFuture
     * 4. Retorna WorkflowBatchExecution imediatamente
     *
     * @param config Configuração do batch
     * @param batchName Nome identificador do batch (opcional)
     * @param phaseIndex Índice da fase da timeline (0, 1, 2, ...), null se não for timeline
     * @param phaseName Nome descritivo da fase da timeline, null se não for timeline
     * @return WorkflowBatchExecution (status=PENDING, depois muda para RUNNING/COMPLETED)
     */
    public WorkflowBatchExecution execute(WorkflowBatchConfig config, String batchName, Integer phaseIndex, String phaseName) {
        log.info("Iniciando execução em batch: name={}, phaseIndex={}, phaseName={}, durationMinutes={}, scenarios={}",
                batchName, phaseIndex, phaseName, config.getDurationMinutes(), config.getScenarios().size());

        // 1. Validar config
        validateConfig(config);

        // 2. Calcular totais
        int totalWorkflows = config.getScenarios().stream()
                .mapToInt(WorkflowScenario::getCount)
                .sum();

        long delayMs = calculateDelay(config.getDurationMinutes(), totalWorkflows);

        log.info("Batch planejado: totalWorkflows={}, delayMs={} ({}ms entre cada execução)",
                totalWorkflows, delayMs, delayMs);

        // 3. Criar WorkflowBatchExecution
        WorkflowBatchExecution execution = WorkflowBatchExecution.builder()
                .batchId(UUID.randomUUID().toString())
                .phaseIndex(phaseIndex)
                .phaseName(phaseName)
                .batchName(batchName)
                .config(config)
                .status(BatchStatus.PENDING)
                .totalWorkflowsPlanned(totalWorkflows)
                .calculatedDelayMs(delayMs)
                .workflowExecutionIds(new ArrayList<>())
                .build();

        // 4. Executar assincronamente
        CompletableFuture.runAsync(() -> executeAsync(execution));

        return execution;
    }

    /**
     * Executa batch de workflows de forma síncrona (bloqueia até concluir disparo).
     *
     * @param execution WorkflowBatchExecution já criado
     */
    private void executeAsync(WorkflowBatchExecution execution) {
        try {
            execution.setStatus(BatchStatus.RUNNING);
            execution.setStartTime(Instant.now());

            log.info("Batch RUNNING: batchId={}, totalWorkflows={}",
                    execution.getBatchId(), execution.getTotalWorkflowsPlanned());

            // 1. Preparar lista de execuções (expandir scenarios)
            List<WorkflowExecutionPlan> plans = prepareExecutionPlans(execution.getConfig());

            // 2. Randomizar ordem se configurado
            if (Boolean.TRUE.equals(execution.getConfig().getRandomizeOrder())) {
                Collections.shuffle(plans);
                log.info("Ordem de execução randomizada: {} workflows", plans.size());
            }

            // 3. Disparar workflows com delay
            for (int i = 0; i < plans.size(); i++) {
                WorkflowExecutionPlan plan = plans.get(i);

                try {
                    // Criar workflow com virtualIdRef único
                    Workflow workflow = createWorkflowWithUniqueRefs(plan.getWorkflow(), plan.getInstanceNumber());

                    // Criar WorkflowExecution (status=PENDING)
                    WorkflowExecution wfExecution = WorkflowExecution.builder()
                            .workflow(workflow)
                            .phaseIndex(execution.getPhaseIndex())
                            .phaseName(execution.getPhaseName())
                            .status(WorkflowStatus.PENDING)
                            .build();

                    // Salvar no repository (gera executionId)
                    wfExecution = workflowExecutionRepository.save(wfExecution);

                    // Disparar workflow assíncrono
                    workflowExecutor.executeAsynchronous(wfExecution);

                    // Adicionar executionId ao batch
                    execution.getWorkflowExecutionIds().add(wfExecution.getExecutionId());

                    log.info("Workflow disparado: scenario={}, instance={}/{}, executionId={}",
                            plan.getScenarioName(), plan.getInstanceNumber(), plan.getScenarioCount(),
                            wfExecution.getExecutionId());

                    // Aguardar delay (exceto no último workflow)
                    if (i < plans.size() - 1) {
                        Thread.sleep(execution.getCalculatedDelayMs());
                    }

                } catch (Exception e) {
                    log.error("Erro ao disparar workflow: scenario={}, instance={}",
                            plan.getScenarioName(), plan.getInstanceNumber(), e);
                    // Continua disparando próximos workflows
                }
            }

            // 4. Marcar como completado
            execution.setStatus(BatchStatus.COMPLETED);
            execution.setEndTime(Instant.now());
            execution.setDurationMs(Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis());

            log.info("Batch COMPLETED: batchId={}, dispatched={}/{}, durationMs={}",
                    execution.getBatchId(), execution.getWorkflowExecutionIds().size(),
                    execution.getTotalWorkflowsPlanned(), execution.getDurationMs());

        } catch (Exception e) {
            log.error("Erro fatal na execução do batch: batchId={}", execution.getBatchId(), e);
            execution.setStatus(BatchStatus.COMPLETED);
            execution.setEndTime(Instant.now());
            execution.setDurationMs(Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis());
            execution.setErrorMessage(e.getMessage());
        }
    }

    /**
     * Prepara lista de WorkflowExecutionPlan (expandindo scenarios).
     *
     * Exemplo:
     * scenarios = [
     *   {scenarioName: "fluxo-completo", count: 2, workflow: ...},
     *   {scenarioName: "cancelar", count: 1, workflow: ...}
     * ]
     *
     * Retorna:
     * [
     *   {scenarioName: "fluxo-completo", instance: 1, workflow: ...},
     *   {scenarioName: "fluxo-completo", instance: 2, workflow: ...},
     *   {scenarioName: "cancelar", instance: 1, workflow: ...}
     * ]
     *
     * @param config Configuração do batch
     * @return Lista de planos de execução
     */
    private List<WorkflowExecutionPlan> prepareExecutionPlans(WorkflowBatchConfig config) {
        List<WorkflowExecutionPlan> plans = new ArrayList<>();

        for (WorkflowScenario scenario : config.getScenarios()) {
            for (int i = 1; i <= scenario.getCount(); i++) {
                WorkflowExecutionPlan plan = new WorkflowExecutionPlan(
                        scenario.getScenarioName(),
                        i,
                        scenario.getCount(),
                        scenario.getWorkflow()
                );
                plans.add(plan);
            }
        }

        return plans;
    }

    /**
     * Cria cópia do workflow com virtualIdRefs únicos.
     *
     * Adiciona sufixo "_batch_{instance}" a cada virtualIdRef.
     *
     * Exemplo:
     * workflow original: steps[0].virtualIdRef = "atd_1"
     * instance = 5
     * workflow novo: steps[0].virtualIdRef = "atd_1_batch_5"
     *
     * @param original Workflow original
     * @param instanceNumber Número da instância (1, 2, 3, ...)
     * @return Cópia do workflow com virtualIdRefs únicos
     */
    private Workflow createWorkflowWithUniqueRefs(Workflow original, int instanceNumber) {
        // Clonar steps ajustando virtualIdRef
        List<WorkflowStep> newSteps = original.getSteps().stream()
                .map(step -> {
                    String newVirtualIdRef = step.getVirtualIdRef() != null
                        ? step.getVirtualIdRef() + "_batch_" + instanceNumber
                        : null;
                    return WorkflowStep.builder()
                            .stepId(step.getStepId())
                            .stepType(step.getStepType())
                            .commandName(step.getCommandName())
                            .entityName(step.getEntityName())
                            .virtualIdRef(newVirtualIdRef)
                            .mode(step.getMode())
                            .payload(step.getPayload())
                            .dependsOn(step.getDependsOn())
                            .waitForConsistency(step.getWaitForConsistency())
                            .description(step.getDescription())
                            .expectedStatus(step.getExpectedStatus())
                            .aggregateState(step.getAggregateState())
                            .build();
                })
                .collect(Collectors.toList());

        // Criar novo workflow
        return Workflow.builder()
                .workflowName(original.getWorkflowName() + "_batch_" + instanceNumber)
                .description(original.getDescription())
                .tenantId(original.getTenantId())
                .tenantPid(original.getTenantPid())
                .config(original.getConfig())
                .overrides(original.getOverrides())
                .steps(newSteps)
                .build();
    }

    /**
     * Calcula métricas agregadas do batch.
     *
     * Consulta todos workflows individuais e calcula:
     * - Taxa de sucesso
     * - Duração média, mínima, máxima
     * - Total completed/failed/partial/running
     *
     * @param execution WorkflowBatchExecution
     * @return BatchMetrics calculadas
     */
    public BatchMetrics calculateMetrics(WorkflowBatchExecution execution) {
        // Cópia defensiva para evitar ConcurrentModificationException
        List<String> executionIds = new ArrayList<>(execution.getWorkflowExecutionIds());

        List<WorkflowExecution> workflowExecutions = executionIds.stream()
                .map(workflowExecutionRepository::findById)
                .filter(opt -> opt.isPresent())
                .map(opt -> opt.get())
                .collect(Collectors.toList());

        int totalDispatched = execution.getWorkflowExecutionIds().size();
        int totalCompleted = (int) workflowExecutions.stream()
                .filter(wf -> wf.getStatus() == WorkflowStatus.COMPLETED)
                .count();
        int totalFailed = (int) workflowExecutions.stream()
                .filter(wf -> wf.getStatus() == WorkflowStatus.FAILED)
                .count();
        int totalPartial = (int) workflowExecutions.stream()
                .filter(wf -> wf.getStatus() == WorkflowStatus.PARTIAL)
                .count();
        int totalRunning = (int) workflowExecutions.stream()
                .filter(wf -> wf.getStatus() == WorkflowStatus.RUNNING || wf.getStatus() == WorkflowStatus.PENDING)
                .count();

        double successRate = 0.0;
        if (totalCompleted + totalFailed > 0) {
            successRate = (double) totalCompleted / (totalCompleted + totalFailed);
        }

        // Duração média (apenas workflows completados)
        List<Long> durations = workflowExecutions.stream()
                .filter(wf -> wf.getDurationMs() != null)
                .map(WorkflowExecution::getDurationMs)
                .collect(Collectors.toList());

        Double avgDuration = durations.isEmpty() ? null
                : durations.stream().mapToLong(Long::longValue).average().orElse(0.0);
        Long minDuration = durations.isEmpty() ? null
                : durations.stream().mapToLong(Long::longValue).min().orElse(0L);
        Long maxDuration = durations.isEmpty() ? null
                : durations.stream().mapToLong(Long::longValue).max().orElse(0L);

        return BatchMetrics.builder()
                .totalWorkflowsDispatched(totalDispatched)
                .totalCompleted(totalCompleted)
                .totalFailed(totalFailed)
                .totalPartial(totalPartial)
                .totalRunning(totalRunning)
                .successRate(successRate)
                .avgDurationMs(avgDuration)
                .minDurationMs(minDuration)
                .maxDurationMs(maxDuration)
                .build();
    }

    /**
     * Calcula delay entre execuções (distribuição uniforme).
     *
     * Fórmula: delayMs = (durationMinutes * 60 * 1000) / totalWorkflows
     *
     * Exemplo:
     * - durationMinutes = 10
     * - totalWorkflows = 60
     * - delayMs = (10 * 60 * 1000) / 60 = 10000ms = 10s
     *
     * @param durationMinutes Duração total em minutos
     * @param totalWorkflows Total de workflows a executar
     * @return Delay em milissegundos
     */
    private long calculateDelay(Integer durationMinutes, int totalWorkflows) {
        if (totalWorkflows == 0) {
            return 0L;
        }
        return (long) ((durationMinutes * 60 * 1000) / totalWorkflows);
    }

    /**
     * Valida configuração do batch.
     *
     * Validações:
     * - durationMinutes > 0
     * - scenarios não vazio
     * - cada scenario tem count > 0
     *
     * @param config Configuração do batch
     * @throws IllegalArgumentException se config inválida
     */
    private void validateConfig(WorkflowBatchConfig config) {
        if (config.getDurationMinutes() == null || config.getDurationMinutes() <= 0) {
            throw new IllegalArgumentException("durationMinutes deve ser > 0");
        }

        if (config.getScenarios() == null || config.getScenarios().isEmpty()) {
            throw new IllegalArgumentException("scenarios não pode estar vazio");
        }

        for (WorkflowScenario scenario : config.getScenarios()) {
            if (scenario.getCount() == null || scenario.getCount() <= 0) {
                throw new IllegalArgumentException("scenario.count deve ser > 0 para scenario: " + scenario.getScenarioName());
            }
            if (scenario.getWorkflow() == null) {
                throw new IllegalArgumentException("scenario.workflow não pode ser null para scenario: " + scenario.getScenarioName());
            }
        }
    }

    /**
     * Plano de execução individual de workflow.
     *
     * Representa uma instância de um cenário a ser executado.
     */
    private static class WorkflowExecutionPlan {
        private final String scenarioName;
        private final int instanceNumber;
        private final int scenarioCount;
        private final Workflow workflow;

        public WorkflowExecutionPlan(String scenarioName, int instanceNumber, int scenarioCount, Workflow workflow) {
            this.scenarioName = scenarioName;
            this.instanceNumber = instanceNumber;
            this.scenarioCount = scenarioCount;
            this.workflow = workflow;
        }

        public String getScenarioName() {
            return scenarioName;
        }

        public int getInstanceNumber() {
            return instanceNumber;
        }

        public int getScenarioCount() {
            return scenarioCount;
        }

        public Workflow getWorkflow() {
            return workflow;
        }
    }
}
