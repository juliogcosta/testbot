package com.yc.robot.core.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.yc.robot.core.domain.maestro.MaestroWorkflowMapping;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Repositório para carregar e cachear mapeamentos Maestro (toElement → commandName).
 *
 * IMPORTANTE: Mapeamentos NÃO são carregados automaticamente no startup.
 * Devem ser carregados manualmente via endpoint REST: POST /maestro/mappings/load
 *
 * Carrega de arquivos JSON no formato:
 * ./data/maestro-workflow-mappings-{tenantPid}.json
 *
 * Cache em memória com ReadWriteLock para acesso thread-safe.
 *
 * Estrutura:
 * - tenantPid → MaestroWorkflowMapping
 * - Cada MaestroWorkflowMapping contém lista de MaestroElementMapping
 */
@Repository
@Slf4j
@RequiredArgsConstructor
public class MaestroWorkflowMappingRepository {

    @Value("${robot.data-dir:./data}")
    private String dataDir;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    // tenantPid → MaestroWorkflowMapping (cache)
    private final Map<String, MaestroWorkflowMapping> cache = new ConcurrentHashMap<>();

    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    /**
     * Carrega mapeamento do arquivo JSON.
     *
     * @param tenantPid Tenant PID
     * @return MaestroWorkflowMapping carregado
     * @throws IOException Se arquivo não existe ou erro ao ler
     */
    public MaestroWorkflowMapping load(String tenantPid) throws IOException {
        lock.writeLock().lock();
        try {
            File file = new File(dataDir, "maestro-workflow-mappings-" + tenantPid + ".json");
            if (!file.exists()) {
                throw new IOException("Arquivo de mapeamento não encontrado: " + file.getAbsolutePath());
            }

            MaestroWorkflowMapping mapping = objectMapper.readValue(file, MaestroWorkflowMapping.class);

            if (!mapping.isValid()) {
                throw new IllegalStateException("Mapeamento inválido no arquivo: " + file.getAbsolutePath());
            }

            cache.put(tenantPid, mapping);
            log.info("Mapeamento Maestro carregado: tenantPid={}, boundedContext={}, aggregateName={}, elements={}",
                    tenantPid, mapping.getBoundedContext(), mapping.getAggregateName(), mapping.getElements().size());

            return mapping;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Busca mapeamento no cache.
     *
     * @param tenantPid Tenant PID
     * @return MaestroWorkflowMapping ou null se não carregado
     */
    public MaestroWorkflowMapping findByTenantPid(String tenantPid) {
        lock.readLock().lock();
        try {
            return cache.get(tenantPid);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Verifica se mapeamento está carregado.
     *
     * @param tenantPid Tenant PID
     * @return true se carregado, false caso contrário
     */
    public boolean isLoaded(String tenantPid) {
        lock.readLock().lock();
        try {
            return cache.containsKey(tenantPid);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Remove mapeamento do cache.
     *
     * @param tenantPid Tenant PID
     */
    public void unload(String tenantPid) {
        lock.writeLock().lock();
        try {
            cache.remove(tenantPid);
            log.info("Mapeamento Maestro removido do cache: tenantPid={}", tenantPid);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Salva mapeamento em arquivo JSON (sobrescreve se existir).
     *
     * @param mapping MaestroWorkflowMapping
     * @throws IOException Se erro ao escrever arquivo
     */
    public void save(MaestroWorkflowMapping mapping) throws IOException {
        lock.writeLock().lock();
        try {
            if (!mapping.isValid()) {
                throw new IllegalArgumentException("Mapeamento inválido");
            }

            File file = new File(dataDir, "maestro-workflow-mappings-" + mapping.getTenantPid() + ".json");
            objectMapper.writeValue(file, mapping);

            // Atualiza cache
            cache.put(mapping.getTenantPid(), mapping);

            log.info("Mapeamento Maestro salvo: tenantPid={}, file={}", mapping.getTenantPid(), file.getAbsolutePath());
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Lista todos os tenantPids com mapeamentos carregados.
     *
     * @return Lista de tenantPids
     */
    public List<String> listLoadedTenantPids() {
        lock.readLock().lock();
        try {
            return new ArrayList<>(cache.keySet());
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Busca todos os arquivos de mapeamento disponíveis no disco.
     *
     * @return Lista de tenantPids com arquivos disponíveis
     */
    public List<String> listAvailableTenantPids() {
        File dir = new File(dataDir);
        if (!dir.exists() || !dir.isDirectory()) {
            return Collections.emptyList();
        }

        File[] files = dir.listFiles((d, name) ->
                name.startsWith("maestro-workflow-mappings-") && name.endsWith(".json"));

        if (files == null || files.length == 0) {
            return Collections.emptyList();
        }

        List<String> tenantPids = new ArrayList<>();
        for (File file : files) {
            String name = file.getName();
            // Extrai tenantPid do nome: maestro-workflow-mappings-{tenantPid}.json
            String tenantPid = name
                    .replace("maestro-workflow-mappings-", "")
                    .replace(".json", "");
            tenantPids.add(tenantPid);
        }

        return tenantPids;
    }

    /**
     * Limpa cache inteiro (útil para testes).
     */
    public void clearCache() {
        lock.writeLock().lock();
        try {
            cache.clear();
            log.info("Cache de mapeamentos Maestro limpo");
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Carrega automaticamente todos os mapeamentos disponíveis no disco.
     *
     * @return Quantidade de mapeamentos carregados
     */
    public int loadAll() {
        List<String> available = listAvailableTenantPids();
        int loaded = 0;

        for (String tenantPid : available) {
            try {
                load(tenantPid);
                loaded++;
            } catch (Exception e) {
                log.error("Erro ao carregar mapeamento: tenantPid={}", tenantPid, e);
            }
        }

        log.info("Mapeamentos Maestro carregados: {}/{}", loaded, available.size());
        return loaded;
    }
}
