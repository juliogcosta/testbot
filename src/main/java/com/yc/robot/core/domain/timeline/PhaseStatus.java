package com.yc.robot.core.domain.timeline;

/**
 * Status de execução de uma fase da timeline.
 *
 * Estados possíveis:
 * - PENDING: Aguardando início
 * - SCHEDULED: Agendada para iniciar
 * - RUNNING: Em execução
 * - COMPLETED: Concluída com sucesso
 * - FAILED: Falhou
 * - CANCELLED: Cancelada
 *
 * CICLO 11 - Timeline Batch Executor
 */
public enum PhaseStatus {
	/**
	 * Fase aguardando início.
	 */
	PENDING,

	/**
	 * Fase agendada para iniciar (delay calculado).
	 */
	SCHEDULED,

	/**
	 * Fase em execução (workflows sendo disparados).
	 */
	RUNNING,

	/**
	 * Fase concluída com sucesso (todos workflows disparados).
	 */
	COMPLETED,

	/**
	 * Fase falhou (erro fatal ao executar).
	 */
	FAILED,

	/**
	 * Fase cancelada pelo usuário.
	 */
	CANCELLED
}
