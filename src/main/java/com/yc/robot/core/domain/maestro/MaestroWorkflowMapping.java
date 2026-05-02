package com.yc.robot.core.domain.maestro;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Mapeamento entre comandos CQRS e elementos BPMN do Maestro.
 *
 * Carregado de arquivo JSON no formato:
 * ./data/maestro-workflow-mappings-{tenantPid}.json
 *
 * Exemplo de estrutura:
 * {
 *   "tenantPid": "42f6145z-231y-4af3-9513-4ea11545fe6k",
 *   "tenantId": "9d77f828-5e8c-4807-b554-5a29e85fc37f",
 *   "boundedContext": "assistencia",
 *   "aggregateName": "atendimento",
 *   "version": "1.0",
 *   "createdAt": "2026-03-04T13:00:00Z",
 *   "elements": [...]
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MaestroWorkflowMapping {

    /**
     * Tenant PID (BPMN specification identifier).
     * Usado para identificar qual especificação BPMN carregar do Redis.
     */
    private String tenantPid;

    /**
     * Tenant ID (domain tenant identifier).
     * Usado no header X-Tenant-Id nas chamadas ao persistence-crs/persistence-q.
     */
    private String tenantId;

    /**
     * Bounded Context do agregado.
     * Exemplo: "assistencia"
     */
    private String boundedContext;

    /**
     * Nome do agregado.
     * Exemplo: "atendimento"
     */
    private String aggregateName;

    /**
     * Versão do mapeamento.
     * Permite versionamento de mapeamentos (ex: "1.0", "1.1").
     */
    private String version;

    /**
     * Timestamp de criação do mapeamento.
     */
    private String createdAt;

    /**
     * Lista de elementos mapeados (toElement → commandName).
     */
    private List<MaestroElementMapping> elements;

    /**
     * Busca um elemento pelo toElement.
     *
     * @param toElement Elemento BPMN (formato: {Pool}.{Lane}.{ElementType}.{ElementName})
     * @return MaestroElementMapping correspondente, ou null se não encontrado
     */
    public MaestroElementMapping findElementByToElement(String toElement) {
        if (elements == null || toElement == null) {
            return null;
        }

        return elements.stream()
                .filter(e -> toElement.equals(e.getToElement()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Busca um elemento pelo commandName.
     *
     * Filtra apenas elementos ativos (run=true ou run=null).
     *
     * @param commandName Nome do comando CQRS (ex: "solicitar", "ajustar")
     * @return MaestroElementMapping correspondente, ou null se não encontrado
     */
    public MaestroElementMapping findElementByCommandName(String commandName) {
        if (elements == null || commandName == null) {
            return null;
        }

        return elements.stream()
                .filter(e -> commandName.equals(e.getCommandName()))
                .filter(e -> e.getRun() == null || Boolean.TRUE.equals(e.getRun())) // Apenas elementos ativos
                .findFirst()
                .orElse(null);
    }

    /**
     * Valida se o mapeamento está completo e consistente.
     *
     * @return true se válido, false caso contrário
     */
    public boolean isValid() {
        if (tenantPid == null || tenantPid.isEmpty()) {
            return false;
        }
        if (tenantId == null || tenantId.isEmpty()) {
            return false;
        }
        if (boundedContext == null || boundedContext.isEmpty()) {
            return false;
        }
        if (aggregateName == null || aggregateName.isEmpty()) {
            return false;
        }
        if (elements == null || elements.isEmpty()) {
            return false;
        }

        // Valida cada elemento
        return elements.stream().allMatch(MaestroElementMapping::isValid);
    }
}
