package com.yc.robot.core.domain.maestro;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Entidade JPA para persistir métricas de steps executados via Maestro.
 *
 * Complementa StepExecutionMetric existente, adicionando campos específicos do Maestro:
 * - toElement (elemento BPMN)
 * - maestroStatusCode (HTTP status code do Maestro)
 * - maestroStatus (COMPLETED, FAILED)
 * - maestroEventType (messageFlowPublished, commandExecuted)
 * - maestroDurationMs (tempo de resposta do Maestro)
 * - protocoloDurationMs (tempo de polling até localização do aggregateId)
 *
 * Relacionamento: 1:1 com StepExecutionMetric via stepExecutionId.
 */
@Entity
@Table(name = "maestro_step_metrics")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MaestroStepMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * ID do StepExecution correspondente (relacionamento com StepExecutionMetric).
     */
    @Column(name = "step_execution_id", nullable = false)
    private Long stepExecutionId;

    /**
     * Execution ID do workflow.
     */
    @Column(name = "execution_id", nullable = false, length = 36)
    private String executionId;

    /**
     * Step ID dentro do workflow.
     */
    @Column(name = "step_id", nullable = false)
    private Integer stepId;

    /**
     * Elemento BPMN executado (toElement).
     *
     * Formato: {Pool}.{Lane}.{ElementType}.{ElementName}
     * Exemplo: "Suporte.Cliente.startEvent.Iniciar Solicitacao de Atendimento"
     */
    @Column(name = "to_element", nullable = false, length = 500)
    private String toElement;

    /**
     * Tenant PID usado na chamada ao Maestro.
     */
    @Column(name = "tenant_pid", nullable = false, length = 100)
    private String tenantPid;

    /**
     * Protocolo (UUID) usado para rastreamento (se comando de criação).
     */
    @Column(name = "protocolo", length = 36)
    private String protocolo;

    /**
     * HTTP status code retornado pelo Maestro.
     *
     * Exemplos: 200, 400, 500
     */
    @Column(name = "maestro_status_code")
    private Integer maestroStatusCode;

    /**
     * Status da execução no Maestro.
     *
     * Valores possíveis: "COMPLETED", "FAILED"
     */
    @Column(name = "maestro_status", length = 50)
    private String maestroStatus;

    /**
     * Tipo de evento BPMN retornado pelo Maestro.
     *
     * Exemplos: "messageFlowPublished", "commandExecuted"
     */
    @Column(name = "maestro_event_type", length = 100)
    private String maestroEventType;

    /**
     * Duração da chamada ao Maestro em milissegundos.
     *
     * Medido desde o envio do request até o recebimento da resposta.
     */
    @Column(name = "maestro_duration_ms")
    private Long maestroDurationMs;

    /**
     * Duração do polling até localização do aggregateId (se comando de criação).
     *
     * - null: Comando de transição (não faz polling)
     * - Long: Tempo em ms desde o envio até localização do aggregateId
     */
    @Column(name = "protocolo_duration_ms")
    private Long protocoloDurationMs;

    /**
     * Número de tentativas de polling realizadas (se comando de criação).
     *
     * - 0: Comando de transição (não faz polling)
     * - N: Número de tentativas até localização do aggregateId
     */
    @Column(name = "polling_attempts")
    private Integer pollingAttempts;

    /**
     * Indica se o processInstance retornado foi "PENDING_DATA_ID".
     */
    @Column(name = "pending_data_id")
    private Boolean pendingDataId;

    /**
     * Mensagem de erro do Maestro (se maestroStatus = FAILED).
     */
    @Column(name = "maestro_error", length = 1000)
    private String maestroError;

    /**
     * Detalhes do erro do Maestro.
     */
    @Column(name = "maestro_error_details", length = 5000)
    private String maestroErrorDetails;

    /**
     * Timestamp de criação da métrica.
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
