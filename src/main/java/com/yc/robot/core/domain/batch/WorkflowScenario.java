package com.yc.robot.core.domain.batch;

import com.yc.robot.core.domain.workflow.Workflow;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Cenário de workflow para execução em batch.
 *
 * Define:
 * - Workflow a executar (steps, config, etc.)
 * - Quantas vezes executar esse workflow
 * - Nome identificador do cenário
 *
 * Exemplo:
 * {
 *   "scenarioName": "fluxo-completo",
 *   "count": 10,
 *   "workflow": {
 *     "steps": [...]
 *   }
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowScenario {

    /**
     * Nome identificador do cenário.
     *
     * Usado em logs e métricas para distinguir cenários.
     *
     * Exemplo: "fluxo-completo", "apenas-solicitar", "solicitar-cancelar"
     */
    private String scenarioName;

    /**
     * Definição do workflow a executar.
     *
     * Contém: steps, config, overrides, tenantId, tenantPid, etc.
     */
    private Workflow workflow;

    /**
     * Quantas vezes executar este workflow.
     *
     * Exemplo: 10 (criar 10 agregados executando esse fluxo)
     *
     * Sistema criará virtualIdRef único para cada execução:
     * - Execução 1: atd_base_batch_1
     * - Execução 2: atd_base_batch_2
     * - ...
     * - Execução 10: atd_base_batch_10
     */
    private Integer count;
}
