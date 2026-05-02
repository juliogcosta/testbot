package com.yc.robot.core.repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.config.ApplicationProperties;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Repositório de mapeamento virtualId → id (Long) de entidades.
 *
 * Funcionalidades:
 * - Mapeamento em memória (thread-safe com ConcurrentHashMap)
 * - Persistência em JSON: ./data/virtual-entities-{schemaId}.json
 * - Carregamento automático no startup (se arquivo existe)
 * - Salvamento após cada registro
 *
 * Formato JSON:
 * {
 *   "1": 1,
 *   "2": 2,
 *   "3": 5
 * }
 *
 * DIFERENÇA vs VirtualAggregateRepository:
 * - IDs são Long (não UUID string)
 * - Nomenclatura de arquivos: virtual-entities (não virtual-aggregates)
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class VirtualEntityRepository {

	private final ApplicationProperties properties;
	private final ObjectMapper objectMapper;

	// Mapa: virtualId → id (Long)
	private final Map<Integer, Long> virtualToRealIdMap = new ConcurrentHashMap<>();
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	// schemaId atual (usado no nome do arquivo)
	private String currentSchemaId = "default";

	@PostConstruct
	public void init() {
		log.info("VirtualEntityRepository inicializado (schemaId: {})", currentSchemaId);
	}

	/**
	 * Registra mapeamento virtualId → id.
	 *
	 * @param virtualId ID virtual (1, 2, 3...)
	 * @param id ID real da entidade (Long retornado pelo persistence-crs)
	 */
	public void registerMapping(int virtualId, Long id) {
		lock.writeLock().lock();
		try {
			virtualToRealIdMap.put(virtualId, id);
			log.info("Mapeamento registrado: virtualId={} → id={}", virtualId, id);

			// Salvar em arquivo após cada registro (segurança máxima)
			saveToFile();

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna id (Long) correspondente ao virtualId.
	 *
	 * @param virtualId ID virtual
	 * @return id (Long) ou null se não existe
	 */
	public Long getEntityId(int virtualId) {
		lock.readLock().lock();
		try {
			Long id = virtualToRealIdMap.get(virtualId);
			log.debug("getEntityId({}): {}", virtualId, id != null ? id : "não encontrado");
			return id;
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Verifica se virtualId existe.
	 *
	 * @param virtualId ID virtual
	 * @return true se existe mapeamento
	 */
	public boolean hasVirtualId(int virtualId) {
		lock.readLock().lock();
		try {
			return virtualToRealIdMap.containsKey(virtualId);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna todos os mapeamentos.
	 *
	 * @return Mapa imutável (virtualId → id)
	 */
	public Map<Integer, Long> getAllMappings() {
		lock.readLock().lock();
		try {
			return Map.copyOf(virtualToRealIdMap);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Limpa todos os mapeamentos.
	 */
	public void clear() {
		lock.writeLock().lock();
		try {
			virtualToRealIdMap.clear();
			log.info("Mapeamentos limpos");

			// Salvar arquivo vazio
			saveToFile();

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Define schemaId atual (usado no nome do arquivo).
	 *
	 * @param schemaId ID do schema de entidades
	 */
	public void setSchemaId(String schemaId) {
		lock.writeLock().lock();
		try {
			if (schemaId == null || schemaId.isBlank()) {
				schemaId = "default";
			}

			// Se mudou schemaId, carregar arquivo correspondente
			if (!this.currentSchemaId.equals(schemaId)) {
				log.info("Mudando schemaId: {} → {}", this.currentSchemaId, schemaId);
				this.currentSchemaId = schemaId;
				loadFromFile();
			}

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna schemaId atual.
	 */
	public String getSchemaId() {
		return currentSchemaId;
	}

	/**
	 * Salva mapeamentos em arquivo JSON.
	 */
	public void saveToFile() {
		lock.readLock().lock();
		try {
			Path filePath = getFilePath();

			// Criar diretório se não existir
			Files.createDirectories(filePath.getParent());

			// Serializar para JSON
			String json = objectMapper.writerWithDefaultPrettyPrinter()
					.writeValueAsString(virtualToRealIdMap);

			Files.writeString(filePath, json);

			log.debug("Mapeamentos salvos em: {} ({} registros)", filePath.toAbsolutePath(),
					virtualToRealIdMap.size());

		} catch (IOException e) {
			log.error("Erro ao salvar mapeamentos em arquivo: {}", e.getMessage(), e);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Carrega mapeamentos de arquivo JSON.
	 */
	public void loadFromFile() {
		lock.writeLock().lock();
		try {
			Path filePath = getFilePath();

			if (!Files.exists(filePath)) {
				log.info("Arquivo de mapeamentos não encontrado: {}. Iniciando com mapa vazio.",
						filePath.toAbsolutePath());
				virtualToRealIdMap.clear();
				return;
			}

			log.info("Carregando mapeamentos de: {}", filePath.toAbsolutePath());

			String content = Files.readString(filePath);
			TypeReference<Map<Integer, Long>> typeRef = new TypeReference<>() {
			};

			Map<Integer, Long> loadedData = objectMapper.readValue(content, typeRef);

			virtualToRealIdMap.clear();
			virtualToRealIdMap.putAll(loadedData);

			log.info("Mapeamentos carregados: {} registros", virtualToRealIdMap.size());

		} catch (IOException e) {
			log.error("Erro ao carregar mapeamentos de arquivo: {}", e.getMessage(), e);
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna path do arquivo de mapeamentos.
	 *
	 * Formato: ./data/virtual-entities-{schemaId}.json
	 */
	private Path getFilePath() {
		String dataDir = properties.getDataDir();
		String fileName = String.format("virtual-entities-%s.json", currentSchemaId);
		return Paths.get(dataDir, fileName);
	}
}
