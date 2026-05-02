package com.yc.robot.core.domain.workflow;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resultado da execução de um workflow completo.
 *
 * Contém:
 * - Workflow original (definição)
 * - Status de execução (PENDING, RUNNING, COMPLETED, FAILED, etc.)
 * - Tempos de execução (start, end, duration)
 * - Lista de execuções de steps
 * - Métricas consolidadas (CICLO 5)
 * - Sub-execuções (para aggregateCount > 1 - CICLO 4)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowExecution {

	/**
	 * ID único da execução (UUID).
	 * Gerado automaticamente ao criar WorkflowExecution.
	 */
	private String executionId;

	/**
	 * Índice da fase da timeline batch (0, 1, 2, ...).
	 * null se não for parte de timeline batch.
	 */
	private Integer phaseIndex;

	/**
	 * Nome da fase da timeline batch.
	 * Exemplo: "Fase 1 - Carga Leve", "Fase 2 - Carga Maestro"
	 * null se não for parte de timeline batch.
	 */
	private String phaseName;

	/**
	 * Workflow original (definição submetida pelo usuário).
	 */
	private Workflow workflow;

	/**
	 * Status atual da execução.
	 */
	@Builder.Default
	private WorkflowStatus status = WorkflowStatus.PENDING;

	/**
	 * Timestamp de início da execução.
	 * Null se status=PENDING.
	 */
	private Instant startTime;

	/**
	 * Timestamp de término da execução.
	 * Null se status=PENDING ou RUNNING.
	 */
	private Instant endTime;

	/**
	 * Duração total da execução em milissegundos.
	 * Null se ainda não completou.
	 */
	private Long durationMs;

	/**
	 * Lista de execuções de steps.
	 * Ordem: mesma ordem de execução (pode diferir de workflow.steps se houver dependências).
	 */
	@Builder.Default
	private List<StepExecution> stepExecutions = new ArrayList<>();

	/**
	 * Métricas consolidadas da execução.
	 * Null se collectMetrics=false.
	 *
	 * NOTA: Implementado no CICLO 5
	 */
	// private ExecutionMetrics metrics;  // Descomentado no CICLO 5

	/**
	 * Sub-execuções (quando aggregateCount > 1).
	 * Cada AggregateExecution representa a execução do workflow para 1 agregado específico.
	 * Null se aggregateCount=1.
	 *
	 * CICLO 4: Implementado
	 */
	private List<AggregateExecution> subExecutions;

	/**
	 * Mensagem de erro geral (se workflow falhou completamente).
	 * Null se status=COMPLETED ou PARTIAL.
	 */
	private String errorMessage;

	/**
	 * Progresso da execução (para UI/polling).
	 * Calculado dinamicamente baseado em stepExecutions.
	 *
	 * @return Map com "totalSteps", "completedSteps", "percentage"
	 */
	@JsonIgnore
	public java.util.Map<String, Object> getProgress() {
		int totalSteps = workflow != null && workflow.getSteps() != null
				? workflow.getSteps().size()
				: 0;

		long completedSteps = stepExecutions.stream()
				.filter(step -> step.getStatus() == StepStatus.SUCCESS
						|| step.getStatus() == StepStatus.FAILED
						|| step.getStatus() == StepStatus.SKIPPED)
				.count();

		double percentage = totalSteps > 0
				? (completedSteps * 100.0) / totalSteps
				: 0.0;

		return java.util.Map.of(
				"totalSteps", totalSteps,
				"completedSteps", completedSteps,
				"percentage", percentage);
	}
}
