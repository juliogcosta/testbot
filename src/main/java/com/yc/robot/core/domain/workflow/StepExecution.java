package com.yc.robot.core.domain.workflow;

import java.time.Instant;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resultado da execução de um step dentro de um workflow.
 *
 * Contém informações sobre:
 * - Status (SUCCESS, FAILED, SKIPPED)
 * - Tempos de execução (start, end, duration)
 * - IDs mapeados (virtualId → aggregateId)
 * - Erro (se falhou)
 * - Métricas (CICLO 5)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StepExecution {

	/**
	 * ID do step (referência ao WorkflowStep.stepId).
	 */
	private Integer stepId;

	/**
	 * Nome do comando executado.
	 */
	private String commandName;

	/**
	 * Referência lógica ao virtual ID (do WorkflowStep).
	 */
	private String virtualIdRef;

	/**
	 * Virtual ID real mapeado durante execução.
	 * Exemplo: "atendimento_1" → virtualId=1
	 */
	private Integer virtualId;

	/**
	 * Aggregate ID retornado pelo persistence-crs.
	 * UUID do agregado criado/atualizado.
	 */
	private String aggregateId;

	/**
	 * Status da execução deste step.
	 */
	private StepStatus status;

	/**
	 * Timestamp de início da execução do step.
	 */
	private Instant startTime;

	/**
	 * Timestamp de término da execução do step.
	 */
	private Instant endTime;

	/**
	 * Duração da execução do step em milissegundos.
	 */
	private Long durationMs;

	/**
	 * Mensagem de erro (se status=FAILED).
	 * Null se step executou com sucesso.
	 */
	private String errorMessage;

	/**
	 * Stack trace completo do erro (para debug).
	 * Null se step executou com sucesso.
	 */
	private String errorStackTrace;

	/**
	 * Elementos BPMN aguardando após execução deste step.
	 *
	 * Copiado de MaestroResponse.waitingFor (quando presente).
	 * Útil para debugging e análise de fluxo BPMN.
	 *
	 * null se:
	 * - Maestro não retornou waitingFor (status=COMPLETED)
	 * - Execução não foi via Maestro (executionMode=direct)
	 *
	 * CICLO 8 - waitingFor integration
	 */
	private java.util.List<String> waitingFor;

	/**
	 * Métricas detalhadas deste step (tempos, tamanhos de dados, etc.).
	 * Null se collectMetrics=false.
	 *
	 * NOTA: Implementado no CICLO 5
	 */
	// private StepMetrics metrics;  // Descomentado no CICLO 5
}
