package com.yc.robot.core.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.yc.robot.core.domain.metrics.HttpRequestMetric;

/**
 * Repository JPA para HttpRequestMetric.
 *
 * Queries customizadas para análise de métricas HTTP:
 * - Por executionId (todas requisições de um workflow)
 * - Por serviceType (Maestro, CRS, Q, Auth)
 * - Por bounded context + aggregate
 * - Por período de tempo
 * - Por resultado (sucesso/erro)
 *
 * CICLO 10: Métricas HTTP Detalhadas
 */
@Repository
public interface HttpRequestMetricRepository extends JpaRepository<HttpRequestMetric, Long> {

	/**
	 * Busca todas requisições de uma execução de workflow.
	 *
	 * @param executionId ID da execução
	 * @return Lista de métricas HTTP
	 */
	List<HttpRequestMetric> findByExecutionId(String executionId);

	/**
	 * Busca todas requisições de um tipo de serviço.
	 *
	 * @param serviceType Tipo de serviço (MAESTRO, PERSISTENCE_CRS, etc.)
	 * @return Lista de métricas HTTP
	 */
	List<HttpRequestMetric> findByServiceType(String serviceType);

	/**
	 * Busca requisições de um bounded context + aggregate específico.
	 *
	 * @param boundedContext Bounded context (ex: "assistencia")
	 * @param aggregateName Nome do agregado (ex: "atendimento")
	 * @return Lista de métricas HTTP
	 */
	List<HttpRequestMetric> findByBoundedContextAndAggregateName(
			String boundedContext, String aggregateName);

	/**
	 * Busca requisições a partir de um timestamp.
	 *
	 * @param startTime Timestamp inicial
	 * @return Lista de métricas HTTP
	 */
	@Query("SELECT m FROM HttpRequestMetric m WHERE m.requestTime >= :startTime ORDER BY m.requestTime ASC")
	List<HttpRequestMetric> findByRequestTimeAfter(@Param("startTime") Instant startTime);

	/**
	 * Busca requisições por resultado (sucesso/erro).
	 *
	 * @param resultType Tipo de resultado (SUCCESS, CLIENT_ERROR, SERVER_ERROR)
	 * @return Lista de métricas HTTP
	 */
	List<HttpRequestMetric> findByResultType(String resultType);

	/**
	 * Busca requisições de um comando específico.
	 *
	 * @param commandName Nome do comando (ex: "solicitar")
	 * @return Lista de métricas HTTP
	 */
	List<HttpRequestMetric> findByCommandName(String commandName);

	/**
	 * Busca requisições mais lentas (ordenadas por duração decrescente).
	 *
	 * @return Lista de métricas HTTP ordenadas por durationMs DESC
	 */
	@Query("SELECT m FROM HttpRequestMetric m ORDER BY m.durationMs DESC")
	List<HttpRequestMetric> findSlowestRequests();

	/**
	 * Calcula duração média de requisições por serviceType.
	 *
	 * @param serviceType Tipo de serviço
	 * @return Duração média em ms
	 */
	@Query("SELECT AVG(m.durationMs) FROM HttpRequestMetric m WHERE m.serviceType = :serviceType")
	Double findAvgDurationByServiceType(@Param("serviceType") String serviceType);

	/**
	 * Conta requisições por resultado.
	 *
	 * @param resultType Tipo de resultado
	 * @return Total de requisições
	 */
	Long countByResultType(String resultType);

	/**
	 * Busca todas requisições de um step específico.
	 *
	 * @param executionId ID da execução
	 * @param stepId ID do step
	 * @return Lista de métricas HTTP
	 */
	List<HttpRequestMetric> findByExecutionIdAndStepId(String executionId, Integer stepId);

	/**
	 * Busca requisições em um período de tempo específico.
	 *
	 * @param startTime Timestamp inicial
	 * @param endTime Timestamp final
	 * @return Lista de métricas HTTP ordenadas por requestTime
	 */
	@Query("SELECT m FROM HttpRequestMetric m " +
			"WHERE m.requestTime BETWEEN :startTime AND :endTime " +
			"ORDER BY m.requestTime ASC")
	List<HttpRequestMetric> findByRequestTimeBetween(
			@Param("startTime") Instant startTime,
			@Param("endTime") Instant endTime);
}
