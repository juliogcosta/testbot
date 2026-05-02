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
 * Repositório de mapeamento virtualId → aggregateId (UUID real).
 *
 * Funcionalidades:
 * - Mapeamento em memória (thread-safe com ConcurrentHashMap)
 * - Persistência em JSON: ./data/virtual-aggregates-{specId}.json
 * - Carregamento automático no startup (se arquivo existe)
 * - Salvamento após cada registro (ou sob demanda)
 *
 * Formato JSON:
 * {
 *   "1": "uuid-aaa-bbb-ccc",
 *   "2": "uuid-ddd-eee-fff"
 * }
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class VirtualAggregateRepository {

	private final ApplicationProperties properties;
	private final ObjectMapper objectMapper;

	// Mapa: virtualId → aggregateId (UUID)
	private final Map<Integer, String> virtualToRealIdMap = new ConcurrentHashMap<>();
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	// specId atual (usado no nome do arquivo)
	private String currentSpecId = "default";

	@PostConstruct
	public void init() {
		log.info("VirtualAggregateRepository inicializado (specId: {})", currentSpecId);
	}

	/**
	 * Registra mapeamento virtualId → aggregateId.
	 *
	 * @param virtualId ID virtual (1, 2, 3...)
	 * @param aggregateId UUID real do agregado
	 */
	public void registerMapping(int virtualId, String aggregateId) {
		lock.writeLock().lock();
		try {
			virtualToRealIdMap.put(virtualId, aggregateId);
			log.info("Mapeamento registrado: virtualId={} → aggregateId={}", virtualId, aggregateId);

			// Salvar em arquivo após cada registro (segurança máxima)
			saveToFile();

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna aggregateId correspondente ao virtualId.
	 *
	 * @param virtualId ID virtual
	 * @return aggregateId (UUID) ou null se não existe
	 */
	public String getAggregateId(int virtualId) {
		lock.readLock().lock();
		try {
			String aggregateId = virtualToRealIdMap.get(virtualId);
			log.debug("getAggregateId({}): {}", virtualId, aggregateId != null ? aggregateId : "não encontrado");
			return aggregateId;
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
	 * @return Mapa imutável (virtualId → aggregateId)
	 */
	public Map<Integer, String> getAllMappings() {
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
	 * Define specId atual (usado no nome do arquivo).
	 *
	 * @param specId ID do set de especificações
	 */
	public void setSpecId(String specId) {
		lock.writeLock().lock();
		try {
			if (specId == null || specId.isBlank()) {
				specId = "default";
			}

			// Se mudou specId, carregar arquivo correspondente
			if (!this.currentSpecId.equals(specId)) {
				log.info("Mudando specId: {} → {}", this.currentSpecId, specId);
				this.currentSpecId = specId;
				loadFromFile();
			}

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna specId atual.
	 */
	public String getSpecId() {
		return currentSpecId;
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
			TypeReference<Map<Integer, String>> typeRef = new TypeReference<>() {
			};

			Map<Integer, String> loadedData = objectMapper.readValue(content, typeRef);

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
	 * Formato: ./data/virtual-aggregates-{specId}.json
	 */
	private Path getFilePath() {
		String dataDir = properties.getDataDir();
		String fileName = String.format("virtual-aggregates-%s.json", currentSpecId);
		return Paths.get(dataDir, fileName);
	}
}
