package com.yc.robot.core.resolver;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.config.ApplicationProperties;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Gerencia pool de IDs de entidades pré-configurados.
 *
 * Carrega arquivo: ./data/entity-references.json
 *
 * Formato:
 * {
 *   "assistencia.atendimento": {
 *     "cliente": [1, 2, 3, 4, 5],
 *     "servico": [10, 11, 12],
 *     "prestador": [20, 21, 22, 23]
 *   },
 *   "vendas.pedido": {
 *     "cliente": [1, 2, 3],
 *     "produto": [100, 101, 102, 103, 104]
 *   }
 * }
 *
 * Thread-safe: Usa ReadWriteLock para acesso concorrente.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EntityReferenceConfig {

	private final ApplicationProperties properties;
	private final ObjectMapper objectMapper;

	// Cache: aggregateFQN -> {entityName -> [IDs]}
	private final Map<String, Map<String, List<Long>>> referencePool = new ConcurrentHashMap<>();
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	@PostConstruct
	public void loadReferences() {
		try {
			Path filePath = getFilePath();

			if (!Files.exists(filePath)) {
				log.info("Arquivo entity-references.json não encontrado em {}. Pool de referências vazio.",
						filePath.toAbsolutePath());
				return;
			}

			log.info("Carregando entity-references.json de: {}", filePath.toAbsolutePath());

			String content = Files.readString(filePath);
			TypeReference<Map<String, Map<String, List<Long>>>> typeRef = new TypeReference<>() {
			};

			Map<String, Map<String, List<Long>>> loadedData = objectMapper.readValue(content, typeRef);

			lock.writeLock().lock();
			try {
				referencePool.clear();
				referencePool.putAll(loadedData);
				log.info("entity-references.json carregado com sucesso: {} agregados configurados",
						referencePool.size());

				// Log detalhado (DEBUG)
				referencePool.forEach((aggregateFQN, entities) -> log.debug(
						"Pool carregado: {} -> {} entidades ({})",
						aggregateFQN, entities.size(), entities.keySet()));

			} finally {
				lock.writeLock().unlock();
			}

		} catch (IOException e) {
			log.error("Erro ao carregar entity-references.json: {}", e.getMessage(), e);
		}
	}

	/**
	 * Retorna lista de IDs disponíveis para uma entidade.
	 *
	 * @param aggregateFQN Nome completo do agregado (ex: "assistencia.atendimento")
	 * @param entityName Nome da entidade (ex: "cliente", "prestador")
	 * @return Lista de IDs (ou null se não configurado)
	 */
	public List<Long> getAvailableIds(String aggregateFQN, String entityName) {
		lock.readLock().lock();
		try {
			Map<String, List<Long>> entities = referencePool.get(aggregateFQN);
			if (entities == null) {
				log.debug("Pool não configurado para agregado: {}", aggregateFQN);
				return null;
			}

			List<Long> ids = entities.get(entityName);
			if (ids == null || ids.isEmpty()) {
				log.debug("Pool não configurado para entidade: {}.{}", aggregateFQN, entityName);
				return null;
			}

			log.debug("IDs disponíveis para {}.{}: {}", aggregateFQN, entityName, ids);
			return Collections.unmodifiableList(ids); // Imutável para segurança

		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Verifica se existe pool configurado para um agregado.
	 *
	 * @param aggregateFQN Nome completo do agregado
	 * @return true se existe pool configurado
	 */
	public boolean hasPool(String aggregateFQN) {
		lock.readLock().lock();
		try {
			return referencePool.containsKey(aggregateFQN);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna todos os agregados configurados.
	 *
	 * @return Lista de nomes completos de agregados
	 */
	public List<String> getConfiguredAggregates() {
		lock.readLock().lock();
		try {
			return List.copyOf(referencePool.keySet());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna path do arquivo entity-references.json.
	 */
	private Path getFilePath() {
		String dataDir = properties.getDataDir();
		return Paths.get(dataDir, "entity-references.json");
	}

	/**
	 * Salva pool atual no arquivo entity-references.json.
	 * Útil para atualizar configuração programaticamente.
	 */
	public void saveToFile() {
		lock.readLock().lock();
		try {
			Path filePath = getFilePath();

			// Criar diretório se não existir
			Files.createDirectories(filePath.getParent());

			String json = objectMapper.writerWithDefaultPrettyPrinter()
					.writeValueAsString(referencePool);

			Files.writeString(filePath, json);

			log.info("entity-references.json salvo em: {}", filePath.toAbsolutePath());

		} catch (IOException e) {
			log.error("Erro ao salvar entity-references.json: {}", e.getMessage(), e);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Adiciona IDs ao pool de uma entidade (útil para testes ou configuração dinâmica).
	 *
	 * @param aggregateFQN Nome completo do agregado
	 * @param entityName Nome da entidade
	 * @param ids Lista de IDs
	 */
	public void addEntityIds(String aggregateFQN, String entityName, List<Long> ids) {
		lock.writeLock().lock();
		try {
			referencePool
					.computeIfAbsent(aggregateFQN, k -> new ConcurrentHashMap<>())
					.put(entityName, ids);

			log.debug("IDs adicionados ao pool: {}.{} = {}", aggregateFQN, entityName, ids);

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Limpa todo o pool de referências.
	 */
	public void clear() {
		lock.writeLock().lock();
		try {
			referencePool.clear();
			log.info("Pool de referências limpo");
		} finally {
			lock.writeLock().unlock();
		}
	}
}
