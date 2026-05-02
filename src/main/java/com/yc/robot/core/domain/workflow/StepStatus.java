package com.yc.robot.core.domain.workflow;

/**
 * Status de execução de um step dentro de um workflow.
 *
 * Estados possíveis:
 * - PENDING: Step aguardando execução (dependências não satisfeitas)
 * - RUNNING: Step em execução
 * - SUCCESS: Step executado com sucesso
 * - FAILED: Step falhou (comando retornou erro)
 * - SKIPPED: Step pulado (dependência falhou e stopOnError=false)
 */
public enum StepStatus {
	/**
	 * Step aguardando execução (dependências não satisfeitas).
	 */
	PENDING,

	/**
	 * Step em execução.
	 */
	RUNNING,

	/**
	 * Step executado com sucesso.
	 */
	SUCCESS,

	/**
	 * Step falhou (comando retornou erro).
	 */
	FAILED,

	/**
	 * Step pulado (dependência falhou e stopOnError=false).
	 */
	SKIPPED
}
