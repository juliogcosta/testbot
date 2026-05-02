package com.yc.robot.core.repository;

import com.yc.robot.core.domain.maestro.MaestroStepMetric;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repositório JPA para métricas de steps executados via Maestro.
 *
 * Permite consultas complexas para análise de performance e observabilidade:
 * - Buscar por execution_id
 * - Buscar por tenant_pid
 * - Buscar por protocolo
 * - Agregar métricas (duração média, taxa de sucesso, etc.)
 */
@Repository
public interface MaestroStepMetricRepository extends JpaRepository<MaestroStepMetric, Long> {

    /**
     * Busca todas as métricas de um workflow execution.
     *
     * @param executionId Execution ID do workflow
     * @return Lista de métricas ordenadas por step_id
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.executionId = :executionId ORDER BY m.stepId")
    List<MaestroStepMetric> findByExecutionId(@Param("executionId") String executionId);

    /**
     * Busca métrica de um step específico dentro de um workflow.
     *
     * @param executionId Execution ID do workflow
     * @param stepId Step ID
     * @return Optional contendo a métrica se encontrada
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.executionId = :executionId AND m.stepId = :stepId")
    Optional<MaestroStepMetric> findByExecutionIdAndStepId(
            @Param("executionId") String executionId,
            @Param("stepId") Integer stepId
    );

    /**
     * Busca métricas por tenant PID.
     *
     * @param tenantPid Tenant PID
     * @return Lista de métricas ordenadas por data de criação (mais recentes primeiro)
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.tenantPid = :tenantPid ORDER BY m.createdAt DESC")
    List<MaestroStepMetric> findByTenantPid(@Param("tenantPid") String tenantPid);

    /**
     * Busca métricas por protocolo (útil para rastrear comando de criação).
     *
     * @param protocolo Protocolo (UUID)
     * @return Lista de métricas (geralmente 1 resultado)
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.protocolo = :protocolo")
    List<MaestroStepMetric> findByProtocolo(@Param("protocolo") String protocolo);

    /**
     * Busca métricas por toElement (útil para análise de performance de elemento BPMN específico).
     *
     * @param toElement Elemento BPMN
     * @return Lista de métricas ordenadas por data de criação
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.toElement = :toElement ORDER BY m.createdAt DESC")
    List<MaestroStepMetric> findByToElement(@Param("toElement") String toElement);

    /**
     * Busca métricas por status do Maestro.
     *
     * @param maestroStatus Status do Maestro (ex: "COMPLETED", "FAILED")
     * @return Lista de métricas
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.maestroStatus = :maestroStatus ORDER BY m.createdAt DESC")
    List<MaestroStepMetric> findByMaestroStatus(@Param("maestroStatus") String maestroStatus);

    /**
     * Busca métricas que tiveram PENDING_DATA_ID (comandos de criação assíncrona).
     *
     * @return Lista de métricas
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.pendingDataId = true ORDER BY m.createdAt DESC")
    List<MaestroStepMetric> findPendingDataIdMetrics();

    /**
     * Calcula duração média do Maestro por toElement.
     *
     * @param toElement Elemento BPMN
     * @return Duração média em ms
     */
    @Query("SELECT AVG(m.maestroDurationMs) FROM MaestroStepMetric m WHERE m.toElement = :toElement AND m.maestroDurationMs IS NOT NULL")
    Double calculateAvgMaestroDuration(@Param("toElement") String toElement);

    /**
     * Calcula duração média de polling por toElement.
     *
     * @param toElement Elemento BPMN
     * @return Duração média de polling em ms
     */
    @Query("SELECT AVG(m.protocoloDurationMs) FROM MaestroStepMetric m WHERE m.toElement = :toElement AND m.protocoloDurationMs IS NOT NULL")
    Double calculateAvgPollingDuration(@Param("toElement") String toElement);

    /**
     * Conta total de execuções por toElement.
     *
     * @param toElement Elemento BPMN
     * @return Total de execuções
     */
    @Query("SELECT COUNT(m) FROM MaestroStepMetric m WHERE m.toElement = :toElement")
    Long countByToElement(@Param("toElement") String toElement);

    /**
     * Conta execuções bem-sucedidas por toElement.
     *
     * @param toElement Elemento BPMN
     * @return Total de execuções com sucesso
     */
    @Query("SELECT COUNT(m) FROM MaestroStepMetric m WHERE m.toElement = :toElement AND m.maestroStatus = 'COMPLETED'")
    Long countSuccessByToElement(@Param("toElement") String toElement);

    /**
     * Conta execuções falhadas por toElement.
     *
     * @param toElement Elemento BPMN
     * @return Total de execuções com falha
     */
    @Query("SELECT COUNT(m) FROM MaestroStepMetric m WHERE m.toElement = :toElement AND m.maestroStatus = 'FAILED'")
    Long countFailuresByToElement(@Param("toElement") String toElement);

    /**
     * Calcula taxa de sucesso por toElement (%).
     *
     * @param toElement Elemento BPMN
     * @return Taxa de sucesso (0.0 a 100.0)
     */
    @Query("""
        SELECT
            CASE
                WHEN COUNT(m) = 0 THEN 0.0
                ELSE (COUNT(CASE WHEN m.maestroStatus = 'COMPLETED' THEN 1 END) * 100.0 / COUNT(m))
            END
        FROM MaestroStepMetric m
        WHERE m.toElement = :toElement
    """)
    Double calculateSuccessRate(@Param("toElement") String toElement);

    /**
     * Busca métricas por tenant PID e status.
     *
     * @param tenantPid Tenant PID
     * @param maestroStatus Status do Maestro
     * @return Lista de métricas
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.tenantPid = :tenantPid AND m.maestroStatus = :maestroStatus ORDER BY m.createdAt DESC")
    List<MaestroStepMetric> findByTenantPidAndStatus(
            @Param("tenantPid") String tenantPid,
            @Param("maestroStatus") String maestroStatus
    );

    /**
     * Busca top N métricas mais lentas (maior maestroDurationMs).
     *
     * @param limit Limite de resultados
     * @return Lista de métricas ordenadas por duração (decrescente)
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.maestroDurationMs IS NOT NULL ORDER BY m.maestroDurationMs DESC")
    List<MaestroStepMetric> findTopSlowest(@Param("limit") int limit);

    /**
     * Busca métricas por faixa de duração do Maestro.
     *
     * @param minDurationMs Duração mínima em ms
     * @param maxDurationMs Duração máxima em ms
     * @return Lista de métricas
     */
    @Query("SELECT m FROM MaestroStepMetric m WHERE m.maestroDurationMs BETWEEN :minDurationMs AND :maxDurationMs ORDER BY m.maestroDurationMs")
    List<MaestroStepMetric> findByMaestroDurationRange(
            @Param("minDurationMs") Long minDurationMs,
            @Param("maxDurationMs") Long maxDurationMs
    );

    /**
     * Calcula número médio de tentativas de polling.
     *
     * @return Média de tentativas de polling
     */
    @Query("SELECT AVG(m.pollingAttempts) FROM MaestroStepMetric m WHERE m.pollingAttempts IS NOT NULL AND m.pollingAttempts > 0")
    Double calculateAvgPollingAttempts();

    /**
     * Deleta métricas de um workflow execution.
     *
     * @param executionId Execution ID do workflow
     */
    void deleteByExecutionId(String executionId);

    /**
     * Deleta métricas de um tenant PID.
     *
     * @param tenantPid Tenant PID
     */
    void deleteByTenantPid(String tenantPid);
}
