package com.yc.robot.core.domain.timeline;

import java.util.List;

import com.yc.robot.core.domain.batch.WorkflowScenario;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Definição de uma fase da timeline.
 *
 * Uma fase representa um período de tempo onde um plano de workflows
 * (múltiplos cenários) será executado.
 *
 * Exemplo:
 * - phaseName: "Fase 1 - Carga Leve"
 * - startAfterMinutes: 0 (começa imediatamente)
 * - durationMinutes: 2 (dura 2 minutos)
 * - scenarios: [cenário1, cenário2, ...]
 *
 * CICLO 11 - Timeline Batch Executor
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TimelinePhase {

	/**
	 * Nome identificador da fase.
	 *
	 * Exemplo: "Fase 1 - Carga Leve", "Fase 2 - Carga Pesada"
	 */
	private String phaseName;

	/**
	 * Quando a fase deve começar (a partir do início da timeline).
	 *
	 * Formatos aceitos:
	 * - Integer: "0", "2", "5" = minutos inteiros
	 * - "m:s": "1:30" = 1 minuto e 30 segundos
	 *
	 * Exemplos:
	 * - "0" = começa imediatamente
	 * - "2" = começa após 2 minutos
	 * - "1:30" = começa após 1 minuto e 30 segundos
	 * - "0:45" = começa após 45 segundos
	 */
	private String startAfterMinutes;

	/**
	 * Duração da fase em minutos.
	 *
	 * Workflows serão distribuídos uniformemente ao longo desta duração.
	 *
	 * Exemplo:
	 * - 2 = dura 2 minutos
	 * - 5 = dura 5 minutos
	 */
	private Integer durationMinutes;

	/**
	 * Cenários de workflows a executar nesta fase.
	 *
	 * Reutiliza WorkflowScenario do CICLO 9 (WorkflowBatchConfig).
	 *
	 * Cada cenário contém:
	 * - scenarioName: Nome do cenário
	 * - count: Quantos workflows executar
	 * - workflow: Definição do workflow (com executionMode="maestro" ou "direct")
	 */
	private List<WorkflowScenario> scenarios;
}
