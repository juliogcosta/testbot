package com.yc.robot.core.domain.maestro;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Requisição ao Maestro (motor BPMN).
 *
 * Endpoint: POST http://localhost:8035/process/execute
 * Headers: X-Tenant-PID, Authorization, Content-Type
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MaestroRequest {

    /**
     * Elemento BPMN de entrada.
     * Formato: {Pool}.{Lane}.{ElementType}.{ElementName}
     *
     * Exemplos:
     * - "Suporte.Cliente.startEvent.Iniciar Solicitacao de Atendimento"
     * - "Assistencia.Atendimento.intermediateCatchEvent.Ajustar Atendimento"
     */
    private String toElement;

    /**
     * Payload do comando (já com protocolo adicionado para comandos de criação).
     *
     * Exemplo:
     * {
     *   "protocolo": "abc56dbf-30db-45bb-9b0d-6b07fcd7c389",
     *   "tipodeocorrencia": "pneu_furado",
     *   "cliente": {...},
     *   "veiculo": {...}
     * }
     */
    private Map<String, Object> data;

    /**
     * ID da instância de processo no Maestro.
     *
     * Valores possíveis:
     * - null: Primeira requisição (comando de criação)
     * - "PENDING_DATA_ID": Comando assíncrono (aguardar localização via protocolo)
     * - UUID: Comando processado (usar aggregateId para transição)
     *
     * IMPORTANTE:
     * - Para comandos de CRIAÇÃO: enviar null
     * - Para comandos de TRANSIÇÃO: enviar aggregateId (UUID)
     */
    private String processInstance;
}
