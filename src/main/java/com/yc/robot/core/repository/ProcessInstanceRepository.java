package com.yc.robot.core.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yc.robot.core.domain.maestro.ProcessInstance;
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
 * Repositório para rastrear instâncias de processo no Maestro.
 *
 * Mantém mapeamentos:
 * - processInstanceId → ProcessInstance
 * - protocolo → ProcessInstance (para localização rápida)
 * - virtualId → ProcessInstance (para queries por virtualId)
 *
 * Thread-safe via ReadWriteLock.
 * Persiste snapshots em ./data/process-instances-{tenantPid}.json
 */
@Repository
@Slf4j
@RequiredArgsConstructor
public class ProcessInstanceRepository {

    @Value("${robot.data-dir:./data}")
    private String dataDir;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .enable(SerializationFeature.INDENT_OUTPUT);

    // processInstanceId → ProcessInstance (por tenantPid)
    private final Map<String, Map<String, ProcessInstance>> processInstances = new ConcurrentHashMap<>();

    // protocolo → ProcessInstance (índice secundário)
    private final Map<String, Map<String, ProcessInstance>> protocoloIndex = new ConcurrentHashMap<>();

    // virtualId → ProcessInstance (índice secundário)
    private final Map<String, Map<Integer, ProcessInstance>> virtualIdIndex = new ConcurrentHashMap<>();

    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    @PostConstruct
    public void init() {
        log.info("Inicializando ProcessInstanceRepository...");
        File dir = new File(dataDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
    }

    /**
     * Salva instância de processo.
     *
     * @param instance ProcessInstance
     */
    public void save(ProcessInstance instance) {
        lock.writeLock().lock();
        try {
            String tenantPid = instance.getTenantPid();

            // Índice principal
            processInstances
                    .computeIfAbsent(tenantPid, k -> new ConcurrentHashMap<>())
                    .put(instance.getProcessInstanceId(), instance);

            // Índice por protocolo
            if (instance.getProtocolo() != null) {
                protocoloIndex
                        .computeIfAbsent(tenantPid, k -> new ConcurrentHashMap<>())
                        .put(instance.getProtocolo(), instance);
            }

            // Índice por virtualId
            if (instance.getVirtualId() != null) {
                virtualIdIndex
                        .computeIfAbsent(tenantPid, k -> new ConcurrentHashMap<>())
                        .put(instance.getVirtualId(), instance);
            }

            persistSnapshot(tenantPid);
            log.debug("ProcessInstance salvo: tenantPid={}, processInstanceId={}, virtualId={}, protocolo={}",
                    tenantPid, instance.getProcessInstanceId(), instance.getVirtualId(), instance.getProtocolo());
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Busca instância por processInstanceId.
     *
     * @param tenantPid Tenant PID
     * @param processInstanceId Process Instance ID
     * @return ProcessInstance ou null se não encontrado
     */
    public ProcessInstance findById(String tenantPid, String processInstanceId) {
        lock.readLock().lock();
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            if (tenantInstances == null) {
                return null;
            }
            return tenantInstances.get(processInstanceId);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Busca instância por protocolo.
     *
     * @param tenantPid Tenant PID
     * @param protocolo Protocolo (UUID)
     * @return ProcessInstance ou null se não encontrado
     */
    public ProcessInstance findByProtocolo(String tenantPid, String protocolo) {
        lock.readLock().lock();
        try {
            Map<String, ProcessInstance> index = protocoloIndex.get(tenantPid);
            if (index == null) {
                return null;
            }
            return index.get(protocolo);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Busca instância por virtualId.
     *
     * @param tenantPid Tenant PID
     * @param virtualId Virtual ID
     * @return ProcessInstance ou null se não encontrado
     */
    public ProcessInstance findByVirtualId(String tenantPid, Integer virtualId) {
        lock.readLock().lock();
        try {
            Map<Integer, ProcessInstance> index = virtualIdIndex.get(tenantPid);
            if (index == null) {
                return null;
            }
            return index.get(virtualId);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Lista todas as instâncias de um tenant.
     *
     * @param tenantPid Tenant PID
     * @return Lista de ProcessInstance
     */
    public List<ProcessInstance> findAll(String tenantPid) {
        lock.readLock().lock();
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            if (tenantInstances == null) {
                return Collections.emptyList();
            }
            return new ArrayList<>(tenantInstances.values());
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Lista instâncias por status.
     *
     * @param tenantPid Tenant PID
     * @param status Status (ex: "ACTIVE", "PENDING_CREATION", "POLLING")
     * @return Lista de ProcessInstance
     */
    public List<ProcessInstance> findByStatus(String tenantPid, String status) {
        lock.readLock().lock();
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            if (tenantInstances == null) {
                return Collections.emptyList();
            }

            return tenantInstances.values().stream()
                    .filter(i -> status.equals(i.getStatus()))
                    .collect(Collectors.toList());
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Lista instâncias pendentes (aguardando aggregateId).
     *
     * @param tenantPid Tenant PID
     * @return Lista de ProcessInstance
     */
    public List<ProcessInstance> findPending(String tenantPid) {
        lock.readLock().lock();
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            if (tenantInstances == null) {
                return Collections.emptyList();
            }

            return tenantInstances.values().stream()
                    .filter(i -> i.getAggregateId() == null)
                    .collect(Collectors.toList());
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Verifica se instância existe.
     *
     * @param tenantPid Tenant PID
     * @param processInstanceId Process Instance ID
     * @return true se existe, false caso contrário
     */
    public boolean exists(String tenantPid, String processInstanceId) {
        lock.readLock().lock();
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            return tenantInstances != null && tenantInstances.containsKey(processInstanceId);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Remove instância.
     *
     * @param tenantPid Tenant PID
     * @param processInstanceId Process Instance ID
     */
    public void delete(String tenantPid, String processInstanceId) {
        lock.writeLock().lock();
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            if (tenantInstances == null) {
                return;
            }

            ProcessInstance instance = tenantInstances.remove(processInstanceId);
            if (instance != null) {
                // Remove dos índices secundários
                if (instance.getProtocolo() != null) {
                    Map<String, ProcessInstance> pIndex = protocoloIndex.get(tenantPid);
                    if (pIndex != null) {
                        pIndex.remove(instance.getProtocolo());
                    }
                }

                if (instance.getVirtualId() != null) {
                    Map<Integer, ProcessInstance> vIndex = virtualIdIndex.get(tenantPid);
                    if (vIndex != null) {
                        vIndex.remove(instance.getVirtualId());
                    }
                }

                persistSnapshot(tenantPid);
                log.debug("ProcessInstance removido: tenantPid={}, processInstanceId={}", tenantPid, processInstanceId);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Remove todas as instâncias de um tenant.
     *
     * @param tenantPid Tenant PID
     */
    public void deleteAll(String tenantPid) {
        lock.writeLock().lock();
        try {
            processInstances.remove(tenantPid);
            protocoloIndex.remove(tenantPid);
            virtualIdIndex.remove(tenantPid);

            File file = new File(dataDir, "process-instances-" + tenantPid + ".json");
            if (file.exists()) {
                file.delete();
            }
            log.info("Todas as instâncias removidas: tenantPid={}", tenantPid);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Persiste snapshot das instâncias em JSON.
     *
     * @param tenantPid Tenant PID
     */
    private void persistSnapshot(String tenantPid) {
        try {
            Map<String, ProcessInstance> tenantInstances = processInstances.get(tenantPid);
            if (tenantInstances == null || tenantInstances.isEmpty()) {
                return;
            }

            File file = new File(dataDir, "process-instances-" + tenantPid + ".json");
            objectMapper.writeValue(file, tenantInstances.values());
            log.trace("Snapshot de ProcessInstances persistido: {}", file.getAbsolutePath());
        } catch (IOException e) {
            log.error("Erro ao persistir snapshot de ProcessInstances: tenantPid={}", tenantPid, e);
        }
    }

    /**
     * Carrega snapshot de instâncias do disco (se existir).
     *
     * @param tenantPid Tenant PID
     */
    public void loadSnapshot(String tenantPid) {
        lock.writeLock().lock();
        try {
            File file = new File(dataDir, "process-instances-" + tenantPid + ".json");
            if (!file.exists()) {
                log.debug("Nenhum snapshot de ProcessInstances encontrado: tenantPid={}", tenantPid);
                return;
            }

            ProcessInstance[] loaded = objectMapper.readValue(file, ProcessInstance[].class);

            // Reconstrói índices
            for (ProcessInstance instance : loaded) {
                processInstances
                        .computeIfAbsent(tenantPid, k -> new ConcurrentHashMap<>())
                        .put(instance.getProcessInstanceId(), instance);

                if (instance.getProtocolo() != null) {
                    protocoloIndex
                            .computeIfAbsent(tenantPid, k -> new ConcurrentHashMap<>())
                            .put(instance.getProtocolo(), instance);
                }

                if (instance.getVirtualId() != null) {
                    virtualIdIndex
                            .computeIfAbsent(tenantPid, k -> new ConcurrentHashMap<>())
                            .put(instance.getVirtualId(), instance);
                }
            }

            log.info("Snapshot de ProcessInstances carregado: tenantPid={}, count={}", tenantPid, loaded.length);
        } catch (IOException e) {
            log.error("Erro ao carregar snapshot de ProcessInstances: tenantPid={}", tenantPid, e);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
