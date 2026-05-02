package com.yc.robot.core.domain.timeline;

import java.time.Instant;
import java.util.List;

import com.yc.robot.core.domain.batch.WorkflowScenario;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resultado da execução de uma fase individual.
 *
 * Contém métricas e status da execução de uma fase da timeline.
 *
 * CICLO 11 - Timeline Batch Executor
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class PhaseExecution {

	/**
	 * ID único da fase (UUID).
	 */
	private String phaseId;

	/**
	 * Nome da fase (copiado de TimelinePhase).
	 */
	private String phaseName;

	/**
	 * Status atual da fase (PENDING, RUNNING, COMPLETED, FAILED, CANCELLED).
	 */
	private PhaseStatus status;

	/**
	 * Quando a fase estava agendada para começar.
	 */
	private Instant scheduledStartTime;

	/**
	 * Quando a fase realmente começou.
	 */
	private Instant actualStartTime;

	/**
	 * Quando a fase terminou.
	 */
	private Instant endTime;

	/**
	 * Duração real da fase em milissegundos.
	 */
	private Long durationMs;

	/**
	 * Total de workflows planejados para esta fase.
	 */
	private Integer totalWorkflows;

	/**
	 * Total de workflows completados com sucesso.
	 */
	private Integer completedWorkflows;

	/**
	 * Total de workflows que falharam.
	 */
	private Integer failedWorkflows;

	/**
	 * ID do WorkflowBatchExecution criado para esta fase.
	 *
	 * Permite rastrear de volta ao batch individual.
	 */
	private String batchId;

	/**
	 * Progresso da fase (0.0 a 100.0).
	 *
	 * Calculado como: (completedWorkflows + failedWorkflows) / totalWorkflows * 100
	 */
	private Double progress;

	/**
	 * Tipo de executor detectado nesta fase (maestro ou direct).
	 *
	 * Determinado pelo primeiro workflow.config.executionMode da fase.
	 * Útil para dashboard exibir badge visual.
	 */
	private String executorType;

	/**
	 * Scenarios (workflows) definidos para esta fase.
	 *
	 * Contém a especificação completa dos workflows que foram/estão sendo executados,
	 * incluindo a sequência de comandos (steps) de cada workflow.
	 *
	 * Útil para dashboard exibir especificação completa da fase no modal.
	 */
	private List<WorkflowScenario> scenarios;
}
