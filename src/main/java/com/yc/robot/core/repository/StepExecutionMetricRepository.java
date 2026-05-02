package com.yc.robot.core.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.yc.robot.core.domain.metrics.StepExecutionMetric;

/**
 * Repository JPA para StepExecutionMetric.
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Repository
public interface StepExecutionMetricRepository extends JpaRepository<StepExecutionMetric, Long> {

	/**
	 * Busca steps por execution ID.
	 */
	List<StepExecutionMetric> findByExecutionIdOrderByStepIdAsc(String executionId);

	/**
	 * Busca steps por comando.
	 */
	List<StepExecutionMetric> findByCommandNameOrderByCreatedAtDesc(String commandName);

	/**
	 * Busca steps por status.
	 */
	List<StepExecutionMetric> findByStatusOrderByCreatedAtDesc(String status);

	/**
	 * Busca steps falhados.
	 */
	@Query("SELECT s FROM StepExecutionMetric s WHERE s.status = 'FAILED' ORDER BY s.createdAt DESC")
	List<StepExecutionMetric> findFailedSteps();

	/**
	 * Calcula duração média de um comando.
	 */
	@Query("SELECT AVG(s.durationMs) FROM StepExecutionMetric s WHERE s.commandName = :commandName AND s.status = 'SUCCESS'")
	Double getAverageDurationByCommand(@Param("commandName") String commandName);

	/**
	 * Conta steps por execution ID e status.
	 */
	@Query("SELECT COUNT(s) FROM StepExecutionMetric s WHERE s.executionId = :executionId AND s.status = :status")
	Long countByExecutionIdAndStatus(@Param("executionId") String executionId, @Param("status") String status);
}
