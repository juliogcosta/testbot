package com.yc.robot.core.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/**
 * Repositório para rastrear protocolos gerados pelo exp-robot.
 *
 * Mantém mapeamento: protocolo (UUID) → aggregateId (UUID)
 *
 * Usado para localizar aggregateId após comando de criação assíncrono
 * quando Maestro retorna processInstance = "PENDING_DATA_ID".
 *
 * Thread-safe via ReadWriteLock.
 * Persiste snapshots em ./data/protocolos-{tenantId}.json
 */
@Repository
@Slf4j
@RequiredArgsConstructor
public class ProtocoloRepository {

    @Value("${robot.data-dir:./data}")
    private String dataDir;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT);

    // protocolo → aggregateId (por tenant)
    private final Map<String, Map<String, String>> protocoloToAggregateId = new ConcurrentHashMap<>();

    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    @PostConstruct
    public void init() {
        log.info("Inicializando ProtocoloRepository...");
        File dir = new File(dataDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
    }

    /**
     * Valor especial para marcar protocolos pendentes (aguardando aggregateId).
     * ConcurrentHashMap não aceita null, então usamos "PENDING".
     */
    private static final String PENDING_AGGREGATE_ID = "PENDING";

    /**
     * Registra protocolo gerado para rastreamento.
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID) gerado pelo exp-robot
     */
    public void registerProtocolo(String tenantId, String protocolo) {
        lock.writeLock().lock();
        try {
            protocoloToAggregateId
                    .computeIfAbsent(tenantId, k -> new ConcurrentHashMap<>())
                    .put(protocolo, PENDING_AGGREGATE_ID);  // aggregateId ainda não conhecido

            persistSnapshot(tenantId);
            log.debug("Protocolo registrado: tenantId={}, protocolo={}", tenantId, protocolo);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Associa aggregateId ao protocolo (após polling bem-sucedido).
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     * @param aggregateId Aggregate ID (UUID) localizado no read model
     */
    public void linkAggregateId(String tenantId, String protocolo, String aggregateId) {
        lock.writeLock().lock();
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            if (tenantProtocolos == null) {
                log.warn("Tentativa de linkar aggregateId a protocolo não registrado: tenantId={}, protocolo={}", tenantId, protocolo);
                return;
            }

            tenantProtocolos.put(protocolo, aggregateId);
            persistSnapshot(tenantId);
            log.info("AggregateId linkado ao protocolo: tenantId={}, protocolo={}, aggregateId={}", tenantId, protocolo, aggregateId);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Busca aggregateId associado ao protocolo.
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     * @return AggregateId (UUID) ou null se não localizado ainda
     */
    public String findAggregateIdByProtocolo(String tenantId, String protocolo) {
        lock.readLock().lock();
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            if (tenantProtocolos == null) {
                return null;
            }
            String aggregateId = tenantProtocolos.get(protocolo);
            // Retornar null se ainda pendente (mantém API compatível)
            return PENDING_AGGREGATE_ID.equals(aggregateId) ? null : aggregateId;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Verifica se protocolo existe (foi registrado).
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     * @return true se existe, false caso contrário
     */
    public boolean exists(String tenantId, String protocolo) {
        lock.readLock().lock();
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            return tenantProtocolos != null && tenantProtocolos.containsKey(protocolo);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Lista todos os protocolos pendentes (sem aggregateId) de um tenant.
     *
     * @param tenantId Tenant ID
     * @return Lista de protocolos pendentes
     */
    public List<String> findPendingProtocolos(String tenantId) {
        lock.readLock().lock();
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            if (tenantProtocolos == null) {
                return Collections.emptyList();
            }

            return tenantProtocolos.entrySet().stream()
                    .filter(e -> PENDING_AGGREGATE_ID.equals(e.getValue()))
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toList());
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Lista todos os protocolos (pendentes e resolvidos) de um tenant.
     *
     * @param tenantId Tenant ID
     * @return Mapa protocolo → aggregateId (aggregateId pode ser null se pendente)
     */
    public Map<String, String> findAll(String tenantId) {
        lock.readLock().lock();
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            if (tenantProtocolos == null) {
                return Collections.emptyMap();
            }
            return new HashMap<>(tenantProtocolos);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Remove protocolo (após uso ou limpeza).
     *
     * @param tenantId Tenant ID
     * @param protocolo Protocolo (UUID)
     */
    public void delete(String tenantId, String protocolo) {
        lock.writeLock().lock();
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            if (tenantProtocolos != null) {
                tenantProtocolos.remove(protocolo);
                persistSnapshot(tenantId);
                log.debug("Protocolo removido: tenantId={}, protocolo={}", tenantId, protocolo);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Remove todos os protocolos de um tenant.
     *
     * @param tenantId Tenant ID
     */
    public void deleteAll(String tenantId) {
        lock.writeLock().lock();
        try {
            protocoloToAggregateId.remove(tenantId);
            File file = new File(dataDir, "protocolos-" + tenantId + ".json");
            if (file.exists()) {
                file.delete();
            }
            log.info("Todos os protocolos removidos: tenantId={}", tenantId);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Persiste snapshot dos protocolos em JSON.
     *
     * @param tenantId Tenant ID
     */
    private void persistSnapshot(String tenantId) {
        try {
            Map<String, String> tenantProtocolos = protocoloToAggregateId.get(tenantId);
            if (tenantProtocolos == null || tenantProtocolos.isEmpty()) {
                return;
            }

            File file = new File(dataDir, "protocolos-" + tenantId + ".json");
            objectMapper.writeValue(file, tenantProtocolos);
            log.trace("Snapshot de protocolos persistido: {}", file.getAbsolutePath());
        } catch (IOException e) {
            log.error("Erro ao persistir snapshot de protocolos: tenantId={}", tenantId, e);
        }
    }

    /**
     * Carrega snapshot de protocolos do disco (se existir).
     *
     * @param tenantId Tenant ID
     */
    @SuppressWarnings("unchecked")
    public void loadSnapshot(String tenantId) {
        lock.writeLock().lock();
        try {
            File file = new File(dataDir, "protocolos-" + tenantId + ".json");
            if (!file.exists()) {
                log.debug("Nenhum snapshot de protocolos encontrado: tenantId={}", tenantId);
                return;
            }

            Map<String, String> loaded = objectMapper.readValue(file, Map.class);
            protocoloToAggregateId.put(tenantId, new ConcurrentHashMap<>(loaded));
            log.info("Snapshot de protocolos carregado: tenantId={}, count={}", tenantId, loaded.size());
        } catch (IOException e) {
            log.error("Erro ao carregar snapshot de protocolos: tenantId={}", tenantId, e);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
