package com.yc.robot.core.service.maestro;

import com.yc.robot.core.domain.maestro.MaestroRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Enriquece payloads com campos específicos do Maestro.
 *
 * IMPORTANTE: Este service adiciona campos APÓS a geração de payload via PayloadBuilder.
 * NÃO modifica o PayloadBuilder existente, apenas enriquece o payload gerado.
 *
 * Responsabilidades:
 * 1. Adicionar campo "protocolo" (UUID) para comandos de criação
 * 2. Construir MaestroRequest completo (toElement + data + processInstance)
 *
 * ATENÇÃO:
 * - Campo "id" (aggregateId) já é injetado por PayloadBuilder.injectAggregateIdIfNeeded()
 * - NÃO replicar lógica de injeção de "id" aqui
 * - Apenas adicionar campos específicos do Maestro
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MaestroPayloadEnricher {

    /**
     * Adiciona campo "protocolo" ao payload (comando de criação).
     *
     * REGRA: Campo "protocolo" SOMENTE para comandos de criação via Maestro.
     * Comandos de transição NÃO precisam de protocolo.
     *
     * @param payloadMap Payload gerado por PayloadBuilder (será modificado in-place)
     * @param protocolo UUID do protocolo
     */
    public void addProtocolo(Map<String, Object> payloadMap, String protocolo) {
        if (protocolo == null || protocolo.isBlank()) {
            throw new IllegalArgumentException("Protocolo não pode ser null ou vazio");
        }

        payloadMap.put("protocolo", protocolo);
        log.info("Campo 'protocolo' adicionado ao payload: {}", protocolo);
    }

    /**
     * Constrói MaestroRequest completo.
     *
     * @param toElement Elemento BPMN (formato: {Pool}.{Lane}.{ElementType}.{ElementName})
     * @param payloadMap Payload enriquecido (já contém protocolo se criação, id se transição)
     * @param processInstance Process Instance ID (null para criação, UUID para transição)
     * @return MaestroRequest pronto para envio ao Maestro
     * @throws IllegalArgumentException se toElement null ou vazio
     */
    public MaestroRequest buildMaestroRequest(
            String toElement,
            Map<String, Object> payloadMap,
            String processInstance) {

        if (toElement == null || toElement.isBlank()) {
            throw new IllegalArgumentException("toElement não pode ser null ou vazio");
        }

        if (payloadMap == null || payloadMap.isEmpty()) {
            throw new IllegalArgumentException("payloadMap não pode ser null ou vazio");
        }

        MaestroRequest request = MaestroRequest.builder()
                .toElement(toElement)
                .data(payloadMap)
                .processInstance(processInstance)
                .build();

        log.info("MaestroRequest construído: toElement={}, processInstance={}, payloadFields={}",
                toElement, processInstance, payloadMap.keySet());

        return request;
    }

    /**
     * Valida se payload contém campo "protocolo" (útil para debug).
     *
     * @param payloadMap Payload
     * @return true se contém protocolo, false caso contrário
     */
    public boolean hasProtocolo(Map<String, Object> payloadMap) {
        return payloadMap != null && payloadMap.containsKey("protocolo");
    }

    /**
     * Valida se payload contém campo "id" (útil para debug).
     *
     * @param payloadMap Payload
     * @return true se contém id, false caso contrário
     */
    public boolean hasAggregateId(Map<String, Object> payloadMap) {
        return payloadMap != null && payloadMap.containsKey("id");
    }

    /**
     * Extrai protocolo do payload (se existir).
     *
     * @param payloadMap Payload
     * @return Protocolo (UUID) ou null se não existir
     */
    public String extractProtocolo(Map<String, Object> payloadMap) {
        if (payloadMap == null || !payloadMap.containsKey("protocolo")) {
            return null;
        }
        Object protocolo = payloadMap.get("protocolo");
        return protocolo != null ? protocolo.toString() : null;
    }

    /**
     * Extrai aggregateId do payload (se existir).
     *
     * @param payloadMap Payload
     * @return AggregateId (UUID) ou null se não existir
     */
    public String extractAggregateId(Map<String, Object> payloadMap) {
        if (payloadMap == null || !payloadMap.containsKey("id")) {
            return null;
        }
        Object id = payloadMap.get("id");
        return id != null ? id.toString() : null;
    }
}
