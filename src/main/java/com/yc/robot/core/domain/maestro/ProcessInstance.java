package com.yc.robot.core.domain.maestro;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Representa uma instância de processo no Maestro (motor BPMN).
 *
 * Rastreia o ciclo de vida de um agregado desde a criação até a finalização,
 * vinculando protocolo → processInstance → aggregateId.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessInstance {

    /**
     * ID da instância de processo no Maestro.
     *
     * Valores possíveis:
     * - "PENDING_DATA_ID": Comando de criação assíncrono (aguardar localização via protocolo)
     * - UUID: Comando processado com sucesso (aggregateId)
     *
     * IMPORTANTE:
     * - Se "PENDING_DATA_ID": Iniciar polling no persistence-q usando protocolo
     * - Se UUID: Usar diretamente como aggregateId para comandos de transição
     */
    private String processInstanceId;

    /**
     * Elemento BPMN atual onde a instância está.
     *
     * Formato: {Pool}.{Lane}.{ElementType}.{ElementName}
     * Exemplo: "Assistencia.Atendimento.intermediateCatchEvent.Ajustar Atendimento"
     */
    private String currentElement;

    /**
     * Tenant PID (BPMN specification identifier).
     * Usado no header X-Tenant-PID nas chamadas ao Maestro.
     */
    private String tenantPid;

    /**
     * Virtual ID do agregado (mapeamento lógico).
     * Usado para mapear virtualId → aggregateId no VirtualAggregateRepository.
     */
    private Integer virtualId;

    /**
     * Protocolo (UUID) gerado pelo exp-robot para rastrear comando de criação.
     *
     * REGRAS DE OURO:
     * 1. Gerado pelo exp-robot (UUID.randomUUID())
     * 2. Adicionado ao payload antes de enviar ao Maestro
     * 3. Usado para polling no persistence-q quando processInstance = "PENDING_DATA_ID"
     * 4. NÃO é o processInstance retornado pelo Maestro
     */
    private String protocolo;

    /**
     * Aggregate ID (UUID) retornado pelo persistence-crs após comando de criação.
     *
     * - null: Aguardando localização via polling (processInstance = "PENDING_DATA_ID")
     * - UUID: Agregado localizado com sucesso no read model
     */
    private String aggregateId;

    /**
     * Status da instância de processo.
     *
     * Valores possíveis:
     * - "PENDING_CREATION": Comando de criação enviado ao Maestro (aguardando PENDING_DATA_ID)
     * - "POLLING": Aguardando localização do aggregateId via polling
     * - "ACTIVE": aggregateId localizado, pronto para comandos de transição
     * - "COMPLETED": Processo finalizado com sucesso
     * - "FAILED": Erro durante execução
     */
    private String status;

    /**
     * Timestamp de criação da instância.
     */
    private Instant createdAt;

    /**
     * Timestamp de última atualização.
     */
    private Instant updatedAt;

    /**
     * Mensagem de erro (se status = "FAILED").
     */
    private String errorMessage;

    /**
     * Detalhes do erro (stack trace, se disponível).
     */
    private String errorDetails;
}
