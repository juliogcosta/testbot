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
 * Entidade JPA para métricas de execução de steps individuais.
 *
 * Armazena dados de cada step executado dentro de um workflow.
 * Permite análise granular de performance e falhas.
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "step_execution_metrics", indexes = {
		@Index(name = "idx_execution_id", columnList = "executionId"),
		@Index(name = "idx_command_name", columnList = "commandName"),
		@Index(name = "idx_status", columnList = "status"),
		@Index(name = "idx_aggregate_index", columnList = "aggregateIndex")
})
public class StepExecutionMetric {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 36)
	private String executionId; // FK para WorkflowExecutionMetric

	@Column(nullable = false)
	private Integer stepId;

	@Column(nullable = true, length = 100)
	private String commandName; // Nullable para steps entity-create

	@Column(nullable = true)
	private Integer virtualId; // Nullable para steps entity-create

	@Column(length = 36)
	private String aggregateId;

	@Column(nullable = false, length = 20)
	private String status; // SUCCESS, FAILED, SKIPPED

	@Column(nullable = false)
	private Instant startTime;

	@Column
	private Instant endTime;

	@Column
	private Long durationMs;

	@Column
	private Integer aggregateIndex; // CICLO 4: índice do agregado (0, 1, 2...)

	@Column(length = 100)
	private String virtualIdRef; // Referência lógica ao agregado (ex: "atd_multi")

	@Column(length = 2000)
	private String errorMessage;

	@Column(nullable = false)
	private Instant createdAt;
}
