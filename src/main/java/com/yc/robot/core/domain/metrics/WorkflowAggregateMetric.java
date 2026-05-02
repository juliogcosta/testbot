package com.yc.robot.core.domain.metrics;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Entidade JPA para métricas agregadas por workflow.
 *
 * Armazena estatísticas consolidadas de todas as execuções de um workflow específico.
 * Útil para dashboards e análise de tendências.
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "workflow_aggregate_metrics", indexes = {
		@Index(name = "idx_workflow_name_agg", columnList = "workflowName"),
		@Index(name = "idx_last_execution", columnList = "lastExecutionTime")
})
public class WorkflowAggregateMetric {

	@Id
	@Column(length = 200)
	private String workflowName;

	@Column(nullable = false)
	private Long totalExecutions;

	@Column(nullable = false)
	private Long successCount;

	@Column(nullable = false)
	private Long failedCount;

	@Column(nullable = false)
	private Long partialCount;

	@Column(nullable = false)
	private Double successRate; // 0.0 - 100.0

	@Column(nullable = false)
	private Long avgDurationMs;

	@Column(nullable = false)
	private Long minDurationMs;

	@Column(nullable = false)
	private Long maxDurationMs;

	@Column
	private Instant lastExecutionTime;

	@Column
	private Instant firstExecutionTime;

	@Column(nullable = false)
	private Instant updatedAt;
}
