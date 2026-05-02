package com.yc.robot.core.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.yc.robot.core.domain.metrics.WorkflowExecutionMetric;

/**
 * Repository JPA para WorkflowExecutionMetric.
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Repository
public interface WorkflowExecutionMetricRepository extends JpaRepository<WorkflowExecutionMetric, String> {

	/**
	 * Busca execuções por nome do workflow.
	 */
	List<WorkflowExecutionMetric> findByWorkflowNameOrderByCreatedAtDesc(String workflowName);

	/**
	 * Busca execuções por status.
	 */
	List<WorkflowExecutionMetric> findByStatusOrderByCreatedAtDesc(String status);

	/**
	 * Busca execuções por tenant.
	 */
	List<WorkflowExecutionMetric> findByTenantIdOrderByCreatedAtDesc(String tenantId);

	/**
	 * Busca execuções em intervalo de tempo.
	 */
	List<WorkflowExecutionMetric> findByCreatedAtBetweenOrderByCreatedAtDesc(Instant start, Instant end);

	/**
	 * Busca execuções por workflow e status.
	 */
	List<WorkflowExecutionMetric> findByWorkflowNameAndStatusOrderByCreatedAtDesc(String workflowName, String status);

	/**
	 * Conta execuções por workflow.
	 */
	@Query("SELECT COUNT(w) FROM WorkflowExecutionMetric w WHERE w.workflowName = :workflowName")
	Long countByWorkflowName(@Param("workflowName") String workflowName);

	/**
	 * Busca últimas N execuções.
	 */
	List<WorkflowExecutionMetric> findTop10ByOrderByCreatedAtDesc();
}
