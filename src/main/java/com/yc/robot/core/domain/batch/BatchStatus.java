package com.yc.robot.core.domain.batch;

/**
 * Status de execução em batch.
 *
 * Representa estado de um batch de workflows.
 */
public enum BatchStatus {
    /**
     * Batch registrado, aguardando início.
     */
    PENDING,

    /**
     * Batch em execução (disparando workflows).
     */
    RUNNING,

    /**
     * Batch concluído (todos workflows disparados).
     * Workflows individuais podem ainda estar executando.
     */
    COMPLETED
}
