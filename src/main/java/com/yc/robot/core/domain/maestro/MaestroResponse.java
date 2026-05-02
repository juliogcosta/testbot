package com.yc.robot.core.domain.maestro;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Resposta do Maestro (motor BPMN).
 *
 * Retornada pelo endpoint: POST http://localhost:8035/process/execute
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class MaestroResponse {

    /**
     * HTTP status code.
     * Exemplo: 200, 400, 500
     */
    private Integer statusCode;

    /**
     * ID da instância de processo no Maestro.
     *
     * Valores possíveis:
     * - "PENDING_DATA_ID": Comando de criação assíncrono (aguardar localização via protocolo)
     * - UUID: Comando processado com sucesso (aggregateId)
     *
     * IMPORTANTE:
     * - Se "PENDING_DATA_ID": Iniciar polling no persistence-q usando protocolo
     * - Se UUID: Usar diretamente como aggregateId
     */
    private String processInstance;

    /**
     * Status da execução no Maestro.
     *
     * Valores observados:
     * - "COMPLETED": Maestro completou processamento (não garante persistência!)
     * - "FAILED": Erro no processamento
     */
    private String status;

    /**
     * Tipo de evento BPMN.
     *
     * Exemplos observados:
     * - "messageFlowPublished"
     * - "commandExecuted"
     */
    private String eventType;

    /**
     * Dados retornados (pode ser echo do payload ou status do agregado).
     *
     * Exemplos:
     * - Comando de criação: echo do payload enviado
     * - Comando de transição: {"status": "AJUSTADO", "aggregateid": "uuid"}
     */
    private Map<String, Object> data;

    /**
     * Resposta da última tarefa executada no Maestro.
     *
     * Exemplo:
     * {
     *   "status": "success",
     *   "data": {...}
     * }
     */
    private Map<String, Object> lastTaskResponse;

    /**
     * Mensagem de erro (se status != COMPLETED).
     */
    private String error;

    /**
     * Detalhes do erro.
     */
    private String details;

    /**
     * Elementos BPMN que podem avançar o processo.
     *
     * Presente APENAS quando status=WAITING_EVENT.
     * Pode conter IDs de:
     * - Comandos CQRS (userTask): ex: "Activity_0joatsc"
     * - Eventos intermediários (timer, message): ex: "Event_0lznfkv"
     *
     * Exemplo: ["Event_0lznfkv"] (timer de 5min)
     *
     * null ou ausente se Maestro não retornou (status=COMPLETED, etc.)
     *
     * CICLO 8 - waitingFor integration
     */
    private java.util.List<String> waitingFor;

    /**
     * Duração em ms (calculado pelo exp-robot, não retornado pelo Maestro).
     * Preenchido pelo MaestroClient após receber resposta.
     */
    private Long durationMs;
}
