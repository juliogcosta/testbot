package com.yc.robot.core.domain.timeline;

/**
 * Status de execução de uma timeline completa.
 *
 * Estados possíveis:
 * - PENDING: Criada, aguardando início
 * - RUNNING: Em execução (alguma fase RUNNING)
 * - COMPLETED: Todas as fases concluídas
 * - FAILED: Falhou (alguma fase crítica falhou)
 * - CANCELLED: Cancelada pelo usuário
 *
 * CICLO 11 - Timeline Batch Executor
 */
public enum TimelineStatus {
	/**
	 * Timeline criada, aguardando início.
	 */
	PENDING,

	/**
	 * Timeline em execução (alguma fase RUNNING).
	 */
	RUNNING,

	/**
	 * Timeline concluída (todas as fases completadas).
	 */
	COMPLETED,

	/**
	 * Timeline falhou (alguma fase crítica falhou).
	 */
	FAILED,

	/**
	 * Timeline cancelada pelo usuário.
	 */
	CANCELLED
}
