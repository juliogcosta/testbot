package com.yc.robot.core.domain.timeline;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resultado da execução de uma timeline completa.
 *
 * Contém status geral, métricas agregadas e lista de PhaseExecution.
 *
 * CICLO 11 - Timeline Batch Executor
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TimelineBatchExecution {

	/**
	 * ID único da timeline (UUID).
	 */
	@Builder.Default
	private String timelineId = UUID.randomUUID().toString();

	/**
	 * Nome identificador da timeline (fornecido pelo usuário).
	 *
	 * Exemplo: "teste-carga-faseada", "carga-mista-maestro-crs"
	 */
	private String timelineName;

	/**
	 * Status atual da timeline (PENDING, RUNNING, COMPLETED, FAILED, CANCELLED).
	 */
	@Builder.Default
	private TimelineStatus status = TimelineStatus.PENDING;

	/**
	 * Quando a timeline começou.
	 */
	private Instant startTime;

	/**
	 * Quando a timeline terminou.
	 */
	private Instant endTime;

	/**
	 * Duração total da timeline em milissegundos.
	 */
	private Long durationMs;

	/**
	 * Lista de execuções de fases (na ordem de execução).
	 */
	@Builder.Default
	private List<PhaseExecution> phases = new ArrayList<>();

	/**
	 * Índice da fase atualmente em execução (0-based).
	 *
	 * null se nenhuma fase em execução ainda.
	 */
	private Integer currentPhaseIndex;

	/**
	 * Fase atualmente em execução.
	 *
	 * null se nenhuma fase em execução ainda.
	 */
	private PhaseExecution currentPhase;

	/**
	 * Total de fases planejadas.
	 */
	private Integer totalPhases;

	/**
	 * Total de workflows planejados (soma de todas as fases).
	 */
	private Integer totalWorkflows;

	/**
	 * Total de workflows completados com sucesso (soma de todas as fases).
	 */
	@Builder.Default
	private Integer completedWorkflows = 0;

	/**
	 * Total de workflows que falharam (soma de todas as fases).
	 */
	@Builder.Default
	private Integer failedWorkflows = 0;

	/**
	 * Taxa de sucesso geral (0.0 a 100.0).
	 *
	 * Calculado como: completedWorkflows / (completedWorkflows + failedWorkflows) * 100
	 */
	private Double successRate;

	/**
	 * Progresso geral da timeline (0.0 a 100.0).
	 *
	 * Calculado como: (fases completadas / total de fases) * 100
	 */
	private Double progress;

	/**
	 * Mensagem de erro geral (se timeline falhou).
	 */
	private String errorMessage;

	/**
	 * Configuração original da timeline (para referência).
	 */
	private TimelineBatchConfig config;
}
