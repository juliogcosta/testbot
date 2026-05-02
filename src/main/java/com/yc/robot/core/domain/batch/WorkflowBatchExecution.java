package com.yc.robot.core.domain.batch;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resultado de execução em batch de workflows.
 *
 * Rastreia:
 * - Status do batch (PENDING, RUNNING, COMPLETED)
 * - Configuração original (durationMinutes, scenarios, etc.)
 * - Workflows individuais disparados (lista de executionIds)
 * - Tempos de execução (start, end, duration)
 * - Métricas agregadas (taxa de sucesso, duração média, etc.)
 *
 * Exemplo de uso:
 * - POST /workflows/batch/execute → cria WorkflowBatchExecution (status=PENDING)
 * - WorkflowBatchExecutor.execute() → atualiza status para RUNNING
 * - A cada workflow disparado → adiciona executionId em workflowExecutionIds
 * - Ao finalizar disparo de todos → status=COMPLETED
 * - GET /workflows/batch/{batchId} → retorna WorkflowBatchExecution com métricas
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowBatchExecution {

    /**
     * ID único da execução em batch.
     *
     * Gerado automaticamente (UUID.randomUUID().toString()).
     * Usado em GET /workflows/batch/{batchId}
     */
    private String batchId;

    /**
     * Índice da fase da timeline batch (0, 1, 2, ...).
     * null se este batch não for parte de uma timeline.
     */
    private Integer phaseIndex;

	/**
	 * Nome da fase da timeline batch.
	 * Exemplo: "Fase 1 - Carga Leve", "Fase 2 - Carga Maestro"
	 * null se este batch não for parte de uma timeline.
	 */
	private String phaseName;

    /**
     * Nome identificador do batch (opcional).
     *
     * Útil para identificar batches em logs e métricas.
     *
     * Exemplo: "teste-carga-fluxo-completo"
     */
    private String batchName;

    /**
     * Configuração original do batch.
     *
     * Contém: durationMinutes, scenarios, distributionStrategy, etc.
     */
    private WorkflowBatchConfig config;

    /**
     * Status atual da execução em batch.
     *
     * - PENDING: Registrado, aguardando início
     * - RUNNING: Disparando workflows
     * - COMPLETED: Todos workflows disparados
     */
    @Builder.Default
    private BatchStatus status = BatchStatus.PENDING;

    /**
     * Timestamp de início da execução do batch.
     *
     * Marcado quando WorkflowBatchExecutor.execute() inicia.
     */
    private Instant startTime;

    /**
     * Timestamp de término da execução do batch.
     *
     * Marcado quando último workflow é disparado.
     *
     * NOTA: Não significa que workflows individuais completaram,
     * apenas que todos foram disparados.
     */
    private Instant endTime;

    /**
     * Duração da execução do batch em milissegundos.
     *
     * Calculado como: endTime - startTime
     *
     * Representa tempo de disparo dos workflows, não tempo de conclusão.
     */
    private Long durationMs;

    /**
     * IDs das execuções de workflows disparadas.
     *
     * Cada elemento é um executionId retornado por WorkflowExecutor.
     *
     * Tamanho desta lista = soma dos counts de todos os scenarios.
     *
     * Exemplo:
     * [
     *   "uuid-1",  // fluxo-completo execução 1
     *   "uuid-2",  // fluxo-completo execução 2
     *   "uuid-3",  // cancelar execução 1
     *   ...
     * ]
     *
     * Use GET /workflows/{executionId} para consultar cada workflow individual.
     */
    @Builder.Default
    private List<String> workflowExecutionIds = new ArrayList<>();

    /**
     * Total de workflows que deveriam ser disparados.
     *
     * Calculado como soma dos counts de todos os scenarios.
     *
     * Usado para tracking de progresso:
     * progressPercentage = (workflowExecutionIds.size() / totalWorkflowsPlanned) * 100
     */
    private Integer totalWorkflowsPlanned;

    /**
     * Delay calculado entre inícios de workflows (em ms).
     *
     * Fórmula: delayMs = (durationMinutes * 60 * 1000) / totalWorkflowsPlanned
     *
     * Exemplo:
     * - durationMinutes = 10
     * - totalWorkflowsPlanned = 60
     * - delayMs = (10 * 60 * 1000) / 60 = 10000ms = 10s
     *
     * Ou seja: 1 workflow a cada 10 segundos por 10 minutos = 60 workflows
     */
    private Long calculatedDelayMs;

    /**
     * Métricas agregadas dos workflows executados.
     *
     * Calculadas sob demanda (quando GET /workflows/batch/{batchId} é chamado).
     *
     * Inclui:
     * - Taxa de sucesso (completed / total)
     * - Duração média, mínima, máxima
     * - Workflows ainda em execução
     *
     * null até que seja calculado.
     */
    private BatchMetrics metrics;

    /**
     * Mensagem de erro (se batch falhou).
     *
     * Exemplo: "Erro ao disparar workflow X: timeout"
     *
     * null se batch executou sem erros.
     */
    private String errorMessage;
}
