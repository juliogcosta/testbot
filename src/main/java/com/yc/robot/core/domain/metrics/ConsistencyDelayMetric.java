package com.yc.robot.core.domain.metrics;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Entidade JPA para rastreamento de delays de consistência eventual.
 *
 * Captura o tempo real de propagação entre:
 * - Write Model (persistence-crs) - onde comando é executado
 * - Read Model (persistence-q) - onde projeção é consultada
 *
 * Dados coletados:
 * - Timing: commandExecutedAt, consistencyAchievedAt, propagationDelayMs
 * - Eficiência: retriesUsed (quantas tentativas até consistência)
 * - Classificação: boundedContext, aggregateName, aggregateId
 * - Rastreamento: executionId, stepId, phaseIndex (vinculação com workflows/timelines)
 *
 * Uso:
 * - Cálculo de delay adaptativo (média móvel dos últimos N minutos)
 * - Análise de performance do sistema de projeção
 * - Identificação de gargalos por bounded context/aggregate
 * - Comparação de propagation delay por fase de timeline
 *
 * CICLO 13: Adaptive Consistency Delay
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "consistency_delay_metrics", indexes = {
		@Index(name = "idx_consistency_bounded_context_aggregate", columnList = "bounded_context,aggregate_name"),
		@Index(name = "idx_consistency_command_executed_at", columnList = "command_executed_at"),
		@Index(name = "idx_consistency_phase_index", columnList = "phase_index"),
		@Index(name = "idx_consistency_execution_id", columnList = "execution_id")
})
public class ConsistencyDelayMetric {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	// ==================== Identificação do Agregado ====================

	/**
	 * ID do agregado (UUID).
	 * Exemplo: "550e8400-e29b-41d4-a716-446655440000"
	 */
	@Column(name = "aggregate_id", nullable = false, length = 36)
	private String aggregateId;

	/**
	 * Bounded context do agregado.
	 * Exemplo: "assistencia", "vendas"
	 */
	@Column(name = "bounded_context", nullable = false, length = 100)
	private String boundedContext;

	/**
	 * Nome do agregado.
	 * Exemplo: "atendimento", "pedido"
	 */
	@Column(name = "aggregate_name", nullable = false, length = 100)
	private String aggregateName;

	// ==================== Rastreamento de Execução ====================

	/**
	 * ID da execução de workflow que originou esta validação.
	 * null se validação não for parte de workflow.
	 */
	@Column(name = "execution_id", length = 36)
	private String executionId;

	/**
	 * ID do step dentro do workflow.
	 * null se validação não for parte de workflow.
	 */
	@Column(name = "step_id")
	private Integer stepId;

	/**
	 * Índice da fase da timeline batch (0, 1, 2, ...).
	 * null se validação não for parte de timeline batch.
	 */
	@Column(name = "phase_index")
	private Integer phaseIndex;

	/**
	 * Nome descritivo da fase da timeline batch.
	 * Exemplo: "Fase 1 - Warm up", "Fase 4 - Peak #1"
	 * null se validação não for parte de timeline batch.
	 */
	@Column(name = "phase_name", length = 200)
	private String phaseName;

	// ==================== Timing de Propagação ====================

	/**
	 * Momento EXATO em que o comando foi executado no persistence-crs (write model).
	 * Precisão: milissegundos (Instant).
	 *
	 * NOTA: Este timestamp é capturado ANTES de waitForConsistency() ser chamado.
	 */
	@Column(name = "command_executed_at", nullable = false)
	private Instant commandExecutedAt;

	/**
	 * Momento EXATO em que a consistência foi alcançada (primeira consulta bem-sucedida no persistence-q).
	 * Precisão: milissegundos (Instant).
	 *
	 * NOTA: Este é o timestamp da primeira validação isConsistent() == true.
	 */
	@Column(name = "consistency_achieved_at", nullable = false)
	private Instant consistencyAchievedAt;

	/**
	 * Tempo de propagação real entre write model e read model (em milissegundos).
	 *
	 * Calculado: consistencyAchievedAt - commandExecutedAt.
	 *
	 * Exemplos típicos:
	 * - Sistema rápido/baixa carga: 50-100ms
	 * - Sistema sob carga média: 200-500ms
	 * - Sistema sob stress: 500-2000ms
	 * - Gargalo/problema: >2000ms
	 */
	@Column(name = "propagation_delay_ms", nullable = false)
	private Long propagationDelayMs;

	// ==================== Eficiência da Validação ====================

	/**
	 * Número de retries necessários até alcançar consistência.
	 *
	 * Valores:
	 * - 0: Consistência alcançada na primeira tentativa (ideal)
	 * - 1-3: Normal em sistema sob carga
	 * - 4-7: Sistema sob stress
	 * - 8+: Possível gargalo
	 */
	@Column(name = "retries_used", nullable = false)
	private Integer retriesUsed;

	/**
	 * Delay inicial usado na validação (ms).
	 *
	 * Útil para análise da eficácia do delay adaptativo:
	 * - Se delay inicial << propagation delay → muitos retries desperdiçados
	 * - Se delay inicial >> propagation delay → validação demorada desnecessariamente
	 */
	@Column(name = "initial_delay_ms", nullable = false)
	private Long initialDelayMs;

	// ==================== Metadados ====================

	/**
	 * Tenant ID associado à validação.
	 */
	@Column(name = "tenant_id", length = 36)
	private String tenantId;

	/**
	 * Timestamp de criação da métrica no banco.
	 */
	@Column(name = "created_at", nullable = false)
	private Instant createdAt;
}
