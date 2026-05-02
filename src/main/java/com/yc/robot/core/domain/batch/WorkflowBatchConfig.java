package com.yc.robot.core.domain.batch;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Configuração de execução em batch de workflows.
 *
 * Define:
 * - Duração total da execução (Y minutos)
 * - Cenários de workflows (cada cenário com N execuções)
 * - Estratégia de distribuição (uniforme, randomizada)
 * - Comportamento (bloquear até conclusão, etc.)
 *
 * Exemplo:
 * {
 *   "durationMinutes": 10,
 *   "scenarios": [
 *     {"scenarioName": "fluxo-completo", "count": 10, "workflow": {...}},
 *     {"scenarioName": "apenas-solicitar", "count": 5, "workflow": {...}}
 *   ],
 *   "distributionStrategy": "uniform",
 *   "randomizeOrder": true
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowBatchConfig {

    /**
     * Duração total do batch em minutos.
     *
     * Durante esse período, os workflows serão iniciados com delay calculado
     * automaticamente para distribuição uniforme.
     *
     * Exemplo: 10 (executar workflows ao longo de 10 minutos)
     */
    private Integer durationMinutes;

    /**
     * Cenários de workflows a executar.
     *
     * Cada cenário define:
     * - Nome identificador
     * - Workflow a executar
     * - Quantas vezes executar
     *
     * Exemplo:
     * [
     *   {"scenarioName": "fluxo-completo", "count": 10, "workflow": {...}},
     *   {"scenarioName": "cancelar", "count": 5, "workflow": {...}}
     * ]
     *
     * Total de execuções = soma dos counts de todos os cenários
     */
    private List<WorkflowScenario> scenarios;

    /**
     * Estratégia de distribuição de execuções.
     *
     * Valores suportados:
     * - "uniform" (default): Delay fixo entre execuções (delayMs = durationMinutes * 60000 / totalExecutions)
     * - "random": Delay aleatório dentro do período (futuro)
     *
     * Por enquanto apenas "uniform" está implementado.
     */
    @Builder.Default
    private String distributionStrategy = "uniform";

    /**
     * Randomizar ordem de execução dos cenários?
     *
     * - true: Cenários executam em ordem aleatória (mais realista para testes de carga)
     * - false: Cenários executam na ordem definida em scenarios[]
     *
     * Default: true (ordem aleatória)
     */
    @Builder.Default
    private Boolean randomizeOrder = true;

    /**
     * Aguardar conclusão de todos workflows antes de retornar?
     *
     * - true: Execução bloqueante (aguarda todos workflows completarem)
     * - false: Execução não bloqueante (retorna após disparar todos workflows)
     *
     * Default: false (não aguarda)
     *
     * NOTA: Quando false, use GET /workflows/batch/{batchId} para monitorar progresso
     */
    @Builder.Default
    private Boolean waitForCompletion = false;
}
