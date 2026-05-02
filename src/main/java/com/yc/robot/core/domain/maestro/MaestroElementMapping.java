package com.yc.robot.core.domain.maestro;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Mapeamento individual de um elemento BPMN para um comando CQRS.
 *
 * Representa a estrutura de um elemento no arquivo JSON de mapeamento:
 * {
 *   "run": true,
 *   "toElement": "Suporte.Cliente.startEvent.Iniciar Solicitacao de Atendimento",
 *   "commandName": "solicitar",
 *   "elementId": "StartEvent_0lskzh7",
 *   "elementName": "Iniciar Solicitacao de Atendimento",
 *   "pool": "Suporte",
 *   "lane": "Cliente",
 *   "type": "startEvent",
 *   "metadata": {
 *     "processInstanceAsDataId": "true"
 *   }
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MaestroElementMapping {

    /**
     * Indica se este elemento deve ser usado pelo exp-robot.
     *
     * Útil para desabilitar elementos temporariamente sem removê-los do mapeamento.
     *
     * - true: Elemento ativo (exp-robot pode executar comando para este elemento)
     * - false: Elemento inativo (exp-robot ignora este elemento)
     *
     * Default: true (se omitido, elemento é considerado ativo)
     */
    @Builder.Default
    private Boolean run = true;

    /**
     * Elemento BPMN completo no formato: {Pool}.{Lane}.{ElementType}.{ElementName}
     *
     * Exemplos:
     * - "Suporte.Cliente.startEvent.Iniciar Solicitacao de Atendimento"
     * - "Assistencia.Atendimento.intermediateCatchEvent.Ajustar Atendimento"
     */
    private String toElement;

    /**
     * Nome do comando CQRS correspondente.
     *
     * Exemplos: "solicitar", "ajustar", "confirmar", "finalizar", "cancelar"
     */
    private String commandName;

    /**
     * ID do elemento no BPMN XML.
     *
     * Exemplo: "StartEvent_0lskzh7", "Event_1q3utx0"
     */
    private String elementId;

    /**
     * Nome legível do elemento BPMN.
     *
     * Exemplo: "Iniciar Solicitacao de Atendimento", "Ajustar Atendimento"
     */
    private String elementName;

    /**
     * Nome do pool BPMN.
     *
     * Exemplos: "Suporte", "Assistencia", "Financeiro"
     */
    private String pool;

    /**
     * Nome da lane BPMN.
     *
     * Exemplos: "Cliente", "Atendimento"
     */
    private String lane;

    /**
     * Tipo do elemento BPMN.
     *
     * Valores possíveis:
     * - "startEvent": Evento de início (comando de criação)
     * - "intermediateCatchEvent": Evento intermediário (comando de transição)
     * - "endEvent": Evento de fim
     * - "userTask": Tarefa manual
     */
    private String type;

    /**
     * Metadados adicionais do elemento (flexível para extensões futuras).
     *
     * Exemplos:
     * - {"processInstanceAsDataId": "true"}: Indica que processInstance será "PENDING_DATA_ID"
     * - {"requiresApproval": "true"}: Elemento requer aprovação manual
     */
    private Map<String, Object> metadata;

    /**
     * Verifica se o elemento representa um comando de criação.
     *
     * Critérios:
     * 1. type = "startEvent", OU
     * 2. metadata["processInstanceAsDataId"] = "true"
     *
     * @return true se é comando de criação, false caso contrário
     */
    public boolean isCreationCommand() {
        if ("startEvent".equals(type)) {
            return true;
        }

        if (metadata != null) {
            Object value = metadata.get("processInstanceAsDataId");
            return "true".equals(String.valueOf(value));
        }

        return false;
    }

    /**
     * Verifica se o elemento representa um comando de transição.
     *
     * Critérios:
     * - type = "intermediateCatchEvent" (ou qualquer tipo que não seja startEvent)
     * - metadata["processInstanceAsDataId"] != "true"
     *
     * @return true se é comando de transição, false caso contrário
     */
    public boolean isTransitionCommand() {
        return !isCreationCommand();
    }

    /**
     * Obtém valor de metadata por chave, com valor padrão.
     *
     * @param key Chave do metadata
     * @param defaultValue Valor padrão se chave não existir
     * @return Valor do metadata ou valor padrão
     */
    public Object getMetadata(String key, Object defaultValue) {
        if (metadata == null || !metadata.containsKey(key)) {
            return defaultValue;
        }
        return metadata.get(key);
    }

    /**
     * Valida se o mapeamento está completo.
     *
     * @return true se válido, false caso contrário
     */
    public boolean isValid() {
        return toElement != null && !toElement.isEmpty()
                && commandName != null && !commandName.isEmpty()
                && elementId != null && !elementId.isEmpty()
                && pool != null && !pool.isEmpty()
                && lane != null && !lane.isEmpty()
                && type != null && !type.isEmpty();
    }
}
