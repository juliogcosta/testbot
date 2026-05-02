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
 * Entidade JPA para métricas de execução de workflows.
 *
 * Armazena dados completos de cada execução de workflow para análise posterior.
 * Persistido em H2 in-memory database.
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "workflow_execution_metrics", indexes = {
		@Index(name = "idx_workflow_name", columnList = "workflowName"),
		@Index(name = "idx_status", columnList = "status"),
		@Index(name = "idx_tenant_id", columnList = "tenantId"),
		@Index(name = "idx_created_at", columnList = "createdAt")
})
public class WorkflowExecutionMetric {

	@Id
	@Column(length = 36)
	private String executionId;

	@Column(nullable = false, length = 200)
	private String workflowName;

	@Column(nullable = false, length = 20)
	private String status; // COMPLETED, FAILED, PARTIAL

	@Column(nullable = false)
	private Instant startTime;

	@Column
	private Instant endTime;

	@Column
	private Long durationMs;

	@Column(nullable = false)
	private Integer totalSteps;

	@Column(nullable = false)
	private Integer completedSteps;

	@Column(nullable = false)
	private Integer failedSteps;

	@Column(nullable = false)
	private Double successRate; // 0.0 - 100.0

	@Column
	private Integer aggregateCount; // CICLO 4: quantos agregados foram criados

	@Column(length = 36)
	private String tenantId;

	@Column(length = 1000)
	private String description;

	@Column(nullable = false)
	private Instant createdAt;

	@Column(length = 2000)
	private String errorMessage;
}
