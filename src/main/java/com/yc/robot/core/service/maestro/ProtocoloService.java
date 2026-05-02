package com.yc.robot.core.service.maestro;

import com.yc.robot.core.repository.ProtocoloRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service para gerenciar protocolos do Maestro.
 *
 * Protocolos são UUIDs gerados pelo exp-robot para rastrear comandos de criação assíncronos.
 * Quando Maestro retorna processInstance = "PENDING_DATA_ID", o protocolo é usado para
 * localizar o aggregateId via polling no persistence-q.
 *
 * IMPORTANTE: Este service NÃO modifica nenhum componente existente do exp-robot.
 * É um componente isolado para suporte ao CICLO 8 (Maestro).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProtocoloService {

    private final ProtocoloRepository protocoloRepository;

    /**
     * Gera novo protocolo (UUID) e registra no repositório.
     *
     * @param tenantId Tenant ID
     * @return Protocolo (UUID)
     */
    public String generateAndRegisterProtocolo(String tenantId) {
        String protocolo = UUID.randomUUID().toString();
        protocoloRepository.registerProtocolo(tenantId, protocolo);
        log.info("Protocolo gerado e registrado: tenantId={}, protocolo={}", tenantId, protocolo);
        return protocolo;
    }

    /**
     * Associa aggregateId ao protocolo (após polling bem-sucedido).
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     * @param aggregateId Aggregate ID (UUID) localizado
     */
    public void linkAggregateId(String tenantId, String protocolo, String aggregateId) {
        protocoloRepository.linkAggregateId(tenantId, protocolo, aggregateId);
        log.info("AggregateId linkado ao protocolo: tenantId={}, protocolo={}, aggregateId={}",
                tenantId, protocolo, aggregateId);
    }

    /**
     * Busca aggregateId associado ao protocolo.
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     * @return AggregateId (UUID) ou null se não localizado ainda
     */
    public String findAggregateIdByProtocolo(String tenantId, String protocolo) {
        return protocoloRepository.findAggregateIdByProtocolo(tenantId, protocolo);
    }

    /**
     * Verifica se protocolo foi registrado.
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     * @return true se existe, false caso contrário
     */
    public boolean exists(String tenantId, String protocolo) {
        return protocoloRepository.exists(tenantId, protocolo);
    }

    /**
     * Lista protocolos pendentes (aguardando aggregateId).
     *
     * @param tenantId Tenant ID
     * @return Lista de protocolos pendentes
     */
    public List<String> findPendingProtocolos(String tenantId) {
        return protocoloRepository.findPendingProtocolos(tenantId);
    }

    /**
     * Lista todos os protocolos (pendentes e resolvidos).
     *
     * @param tenantId Tenant ID
     * @return Mapa protocolo → aggregateId (aggregateId pode ser null se pendente)
     */
    public Map<String, String> findAll(String tenantId) {
        return protocoloRepository.findAll(tenantId);
    }

    /**
     * Remove protocolo (após uso ou limpeza).
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     */
    public void delete(String tenantId, String protocolo) {
        protocoloRepository.delete(tenantId, protocolo);
        log.info("Protocolo removido: tenantId={}, protocolo={}", tenantId, protocolo);
    }

    /**
     * Remove todos os protocolos de um tenant.
     *
     * @param tenantId Tenant ID
     */
    public void deleteAll(String tenantId) {
        protocoloRepository.deleteAll(tenantId);
        log.info("Todos os protocolos removidos: tenantId={}", tenantId);
    }

    /**
     * Carrega snapshot de protocolos do disco (se existir).
     *
     * @param tenantId Tenant ID
     */
    public void loadSnapshot(String tenantId) {
        protocoloRepository.loadSnapshot(tenantId);
    }
}
