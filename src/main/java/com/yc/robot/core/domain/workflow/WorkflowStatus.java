package com.yc.robot.core.domain.workflow;

/**
 * Status de execução de um workflow.
 *
 * Estados possíveis:
 * - PENDING: Workflow registrado, aguardando início de execução
 * - RUNNING: Workflow em execução
 * - COMPLETED: Workflow concluído com sucesso (todos steps executados)
 * - FAILED: Workflow falhou (algum step falhou e stopOnError=true)
 * - PARTIAL: Workflow concluído parcialmente (alguns steps falharam mas stopOnError=false)
 * - ROLLED_BACK: Workflow revertido (rollback executado após falha)
 */
public enum WorkflowStatus {
	/**
	 * Workflow registrado, aguardando início de execução.
	 */
	PENDING,

	/**
	 * Workflow em execução.
	 */
	RUNNING,

	/**
	 * Workflow concluído com sucesso (todos steps executados com sucesso).
	 */
	COMPLETED,

	/**
	 * Workflow falhou (algum step falhou e stopOnError=true).
	 */
	FAILED,

	/**
	 * Workflow concluído parcialmente (alguns steps falharam mas stopOnError=false).
	 */
	PARTIAL,

	/**
	 * Workflow revertido (rollback executado após falha).
	 */
	ROLLED_BACK
}
