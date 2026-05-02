package com.yc.robot.core.domain.workflow;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resultado da execução de um workflow para um agregado específico.
 *
 * Usado quando aggregateCount > 1 (CICLO 4).
 * Representa a execução do workflow completo para 1 dos N agregados criados.
 *
 * Exemplo: aggregateCount=3 → 3 AggregateExecution (aggregate #1, #2, #3)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AggregateExecution {

	/**
	 * Índice deste agregado (0-based).
	 * Exemplo: aggregateCount=3 → aggregateIndex=0, 1, 2
	 */
	private Integer aggregateIndex;

	/**
	 * VirtualId base usado por este agregado.
	 * Exemplo: Se virtualIdRef="atd_1" mapeou para virtualId=10,
	 * então aggregate #0 usa virtualId=10, #1 usa 11, #2 usa 12, etc.
	 */
	private Integer baseVirtualId;

	/**
	 * Status da execução deste agregado.
	 */
	@Builder.Default
	private WorkflowStatus status = WorkflowStatus.PENDING;

	/**
	 * Timestamp de início da execução.
	 */
	private Instant startTime;

	/**
	 * Timestamp de término da execução.
	 */
	private Instant endTime;

	/**
	 * Duração total da execução em milissegundos.
	 */
	private Long durationMs;

	/**
	 * Lista de execuções de steps para este agregado.
	 */
	@Builder.Default
	private List<StepExecution> stepExecutions = new ArrayList<>();

	/**
	 * Mensagem de erro (se falhou).
	 */
	private String errorMessage;
}
