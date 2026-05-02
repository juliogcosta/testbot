package com.yc.robot.core.domain.batch;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Métricas agregadas de uma execução em batch.
 *
 * Calcula estatísticas sobre workflows executados:
 * - Taxa de sucesso/falha
 * - Duração média, mínima, máxima
 * - Workflows ainda em execução
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchMetrics {

    /**
     * Total de workflows disparados.
     */
    private Integer totalWorkflowsDispatched;

    /**
     * Total de workflows completados com sucesso.
     */
    private Integer totalCompleted;

    /**
     * Total de workflows falhados.
     */
    private Integer totalFailed;

    /**
     * Total de workflows parcialmente completados.
     */
    private Integer totalPartial;

    /**
     * Total de workflows ainda em execução.
     * (Quando batch finaliza mas workflows ainda não completaram)
     */
    private Integer totalRunning;

    /**
     * Taxa de sucesso (completed / (completed + failed)).
     * Valor entre 0.0 e 1.0.
     */
    private Double successRate;

    /**
     * Duração média dos workflows em ms.
     */
    private Double avgDurationMs;

    /**
     * Duração mínima em ms.
     */
    private Long minDurationMs;

    /**
     * Duração máxima em ms.
     */
    private Long maxDurationMs;
}
