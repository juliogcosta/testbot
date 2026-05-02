package com.yc.robot.core.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.yc.robot.core.domain.metrics.WorkflowAggregateMetric;

/**
 * Repository JPA para WorkflowAggregateMetric.
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Repository
public interface WorkflowAggregateMetricRepository extends JpaRepository<WorkflowAggregateMetric, String> {

	/**
	 * Busca workflows ordenados por taxa de sucesso (menor para maior - para identificar problemas).
	 */
	List<WorkflowAggregateMetric> findAllByOrderBySuccessRateAsc();

	/**
	 * Busca workflows ordenados por total de execuções (mais executados).
	 */
	List<WorkflowAggregateMetric> findAllByOrderByTotalExecutionsDesc();

	/**
	 * Busca workflows ordenados por duração média (mais lentos).
	 */
	List<WorkflowAggregateMetric> findAllByOrderByAvgDurationMsDesc();

	/**
	 * Busca workflows com taxa de falha acima de um threshold.
	 */
	@Query("SELECT w FROM WorkflowAggregateMetric w WHERE (w.failedCount * 100.0 / w.totalExecutions) > :threshold ORDER BY w.successRate ASC")
	List<WorkflowAggregateMetric> findWorkflowsWithHighFailureRate(double threshold);
}
