package com.yc.robot.core.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.yc.robot.core.domain.metrics.ConsistencyDelayMetric;

/**
 * Repository JPA para métricas de delay de consistência eventual.
 *
 * Queries customizadas:
 * - Média de propagation delay por bounded context/aggregate
 * - Percentis (p50, p90, p95, p99) para análise de latência
 * - Análise temporal (últimos N minutos)
 * - Agrupamento por fase de timeline
 *
 * Usado por AdaptiveDelayCalculator para calcular delay otimizado baseado em histórico.
 *
 * CICLO 13: Adaptive Consistency Delay
 */
@Repository
public interface ConsistencyDelayMetricRepository extends JpaRepository<ConsistencyDelayMetric, Long> {

	/**
	 * Calcula média de propagation delay para um bounded context/aggregate específico.
	 *
	 * Retorna apenas métricas dos últimos N minutos (lookback window).
	 * Usado para delay adaptativo.
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param since Timestamp mínimo (ex: Instant.now().minusSeconds(300) para últimos 5 min)
	 * @return Média de propagationDelayMs (ou null se sem dados)
	 */
	@Query("SELECT AVG(m.propagationDelayMs) FROM ConsistencyDelayMetric m " +
			"WHERE m.boundedContext = :boundedContext " +
			"AND m.aggregateName = :aggregateName " +
			"AND m.commandExecutedAt >= :since")
	Double findAverageDelayByBoundedContextAndAggregate(
			@Param("boundedContext") String boundedContext,
			@Param("aggregateName") String aggregateName,
			@Param("since") Instant since);

	/**
	 * Calcula percentil 95 (p95) de propagation delay.
	 *
	 * Útil para identificar outliers e delays extremos.
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param since Timestamp mínimo
	 * @return Valor de propagationDelayMs no percentil 95
	 */
	@Query(value = "SELECT PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY propagation_delay_ms) " +
			"FROM consistency_delay_metrics " +
			"WHERE bounded_context = :boundedContext " +
			"AND aggregate_name = :aggregateName " +
			"AND command_executed_at >= :since",
			nativeQuery = true)
	Double findP95DelayByBoundedContextAndAggregate(
			@Param("boundedContext") String boundedContext,
			@Param("aggregateName") String aggregateName,
			@Param("since") Instant since);

	/**
	 * Calcula percentil 50 (mediana) de propagation delay.
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param since Timestamp mínimo
	 * @return Mediana de propagationDelayMs
	 */
	@Query(value = "SELECT PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY propagation_delay_ms) " +
			"FROM consistency_delay_metrics " +
			"WHERE bounded_context = :boundedContext " +
			"AND aggregate_name = :aggregateName " +
			"AND command_executed_at >= :since",
			nativeQuery = true)
	Double findP50DelayByBoundedContextAndAggregate(
			@Param("boundedContext") String boundedContext,
			@Param("aggregateName") String aggregateName,
			@Param("since") Instant since);

	/**
	 * Retorna todas as métricas de uma fase específica de timeline.
	 *
	 * Útil para análise comparativa entre fases (warm-up vs peak).
	 *
	 * @param phaseIndex Índice da fase (0, 1, 2, ...)
	 * @return Lista de métricas da fase
	 */
	@Query("SELECT m FROM ConsistencyDelayMetric m WHERE m.phaseIndex = :phaseIndex ORDER BY m.commandExecutedAt")
	List<ConsistencyDelayMetric> findByPhaseIndex(@Param("phaseIndex") Integer phaseIndex);

	/**
	 * Retorna todas as métricas de um workflow específico.
	 *
	 * @param executionId ID da execução do workflow
	 * @return Lista de métricas do workflow
	 */
	@Query("SELECT m FROM ConsistencyDelayMetric m WHERE m.executionId = :executionId ORDER BY m.stepId")
	List<ConsistencyDelayMetric> findByExecutionId(@Param("executionId") String executionId);

	/**
	 * Calcula taxa de sucesso na primeira tentativa (retries = 0).
	 *
	 * Métrica de eficiência do delay adaptativo:
	 * - Taxa alta (>80%): delay inicial está bem calibrado
	 * - Taxa baixa (<50%): delay inicial muito baixo (desperdício de requisições)
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param since Timestamp mínimo
	 * @return Percentual de validações que conseguiram consistência sem retries (0.0 - 100.0)
	 */
	@Query("SELECT (COUNT(m) * 100.0 / (SELECT COUNT(m2) FROM ConsistencyDelayMetric m2 " +
			"WHERE m2.boundedContext = :boundedContext " +
			"AND m2.aggregateName = :aggregateName " +
			"AND m2.commandExecutedAt >= :since)) " +
			"FROM ConsistencyDelayMetric m " +
			"WHERE m.boundedContext = :boundedContext " +
			"AND m.aggregateName = :aggregateName " +
			"AND m.commandExecutedAt >= :since " +
			"AND m.retriesUsed = 0")
	Double findFirstAttemptSuccessRate(
			@Param("boundedContext") String boundedContext,
			@Param("aggregateName") String aggregateName,
			@Param("since") Instant since);

	/**
	 * Retorna todas as métricas de um bounded context nos últimos N minutos.
	 *
	 * @param boundedContext Bounded context
	 * @param since Timestamp mínimo
	 * @return Lista de métricas ordenadas por timestamp
	 */
	@Query("SELECT m FROM ConsistencyDelayMetric m " +
			"WHERE m.boundedContext = :boundedContext " +
			"AND m.commandExecutedAt >= :since " +
			"ORDER BY m.commandExecutedAt DESC")
	List<ConsistencyDelayMetric> findRecentByBoundedContext(
			@Param("boundedContext") String boundedContext,
			@Param("since") Instant since);

	/**
	 * Calcula estatísticas agregadas por bounded context e aggregate.
	 *
	 * Retorna: boundedContext, aggregateName, avgDelay, minDelay, maxDelay, count.
	 *
	 * @param since Timestamp mínimo
	 * @return Lista de arrays [boundedContext, aggregateName, avgDelay, minDelay, maxDelay, count]
	 */
	@Query("SELECT m.boundedContext, m.aggregateName, " +
			"AVG(m.propagationDelayMs), MIN(m.propagationDelayMs), MAX(m.propagationDelayMs), COUNT(m) " +
			"FROM ConsistencyDelayMetric m " +
			"WHERE m.commandExecutedAt >= :since " +
			"GROUP BY m.boundedContext, m.aggregateName " +
			"ORDER BY AVG(m.propagationDelayMs) DESC")
	List<Object[]> findAggregateStatistics(@Param("since") Instant since);
}
