package com.yc.robot.adapter.outbound.redis;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Loader stateful de especificações CQRS/BPMN do Redis.
 *
 * Mantém 1 set de especificações carregado em memória por vez.
 * Especificações são carregadas dinamicamente via loadSpecifications().
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SpecificationLoader {

	private final RedisTemplate<String, String> redisTemplate;
	private final ObjectMapper objectMapper;

	// Estado em memória (1 set de specs por vez)
	private volatile LoadedSpecifications loadedSpecs;

	/**
	 * Carrega especificações do Redis e mantém em memória.
	 *
	 * @param writeModelKey Key do write model no Redis
	 * @param readModelKey Key do read model no Redis
	 * @param processKey Key do processo BPMN no Redis
	 * @return LoadedSpecifications com as specs carregadas
	 */
	public synchronized LoadedSpecifications loadSpecifications(
			String writeModelKey,
			String readModelKey,
			String processKey) {

		log.info("Loading specifications from Redis: writeModel={}, readModel={}, process={}",
				writeModelKey, readModelKey, processKey);

		try {
			JsonNode writeModel = loadFromRedis(writeModelKey, "Write Model");
			JsonNode readModel = loadFromRedis(readModelKey, "Read Model");
			JsonNode process = loadFromRedis(processKey, "Process");

			loadedSpecs = new LoadedSpecifications(
					writeModelKey,
					readModelKey,
					processKey,
					writeModel,
					readModel,
					process);

			log.info("Specifications loaded successfully and stored in memory");
			return loadedSpecs;

		} catch (Exception e) {
			log.error("Failed to load specifications: {}", e.getMessage(), e);
			throw new RuntimeException("Failed to load specifications", e);
		}
	}

	/**
	 * Retorna especificações carregadas em memória.
	 *
	 * @return LoadedSpecifications ou null se nenhuma spec foi carregada
	 */
	public LoadedSpecifications getLoadedSpecifications() {
		return loadedSpecs;
	}

	/**
	 * Verifica se há especificações carregadas.
	 *
	 * @return true se specs estão carregadas
	 */
	public boolean isLoaded() {
		return loadedSpecs != null;
	}

	/**
	 * Limpa especificações da memória.
	 */
	public synchronized void clearSpecifications() {
		log.info("Clearing loaded specifications from memory");
		loadedSpecs = null;
	}

	/**
	 * Carrega apenas write model do Redis.
	 *
	 * @param writeModelKey Key do write model no Redis
	 * @return JsonNode com o write model
	 */
	public JsonNode loadWriteModel(String writeModelKey) {
		return loadFromRedis(writeModelKey, "Write Model");
	}

	/**
	 * Carrega apenas read model do Redis.
	 *
	 * @param readModelKey Key do read model no Redis
	 * @return JsonNode com o read model
	 */
	public JsonNode loadReadModel(String readModelKey) {
		return loadFromRedis(readModelKey, "Read Model");
	}

	/**
	 * Carrega apenas processo BPMN do Redis.
	 *
	 * @param processKey Key do processo no Redis
	 * @return JsonNode com o processo BPMN
	 */
	public JsonNode loadProcess(String processKey) {
		return loadFromRedis(processKey, "Process");
	}

	/**
	 * Carrega JSON do Redis e faz parse.
	 */
	private JsonNode loadFromRedis(String key, String specType) {
		log.debug("Loading {} from Redis: key={}", specType, key);

		String json = redisTemplate.opsForValue().get(key);

		if (json == null || json.isBlank()) {
			log.error("{} not found in Redis: key={}", specType, key);
			throw new RuntimeException(specType + " not found: " + key);
		}

		try {
			JsonNode spec = objectMapper.readTree(json);
			log.debug("{} loaded successfully: {} bytes", specType, json.length());
			return spec;
		} catch (Exception e) {
			log.error("Failed to parse {}: {}", specType, e.getMessage(), e);
			throw new RuntimeException("Failed to parse " + specType, e);
		}
	}

	/**
	 * Classe que encapsula especificações carregadas.
	 */
	public static class LoadedSpecifications {
		private final String writeModelKey;
		private final String readModelKey;
		private final String processKey;
		private final JsonNode writeModel;
		private final JsonNode readModel;
		private final JsonNode process;

		public LoadedSpecifications(
				String writeModelKey,
				String readModelKey,
				String processKey,
				JsonNode writeModel,
				JsonNode readModel,
				JsonNode process) {
			this.writeModelKey = writeModelKey;
			this.readModelKey = readModelKey;
			this.processKey = processKey;
			this.writeModel = writeModel;
			this.readModel = readModel;
			this.process = process;
		}

		public String getWriteModelKey() {
			return writeModelKey;
		}

		public String getReadModelKey() {
			return readModelKey;
		}

		public String getProcessKey() {
			return processKey;
		}

		public JsonNode getWriteModel() {
			return writeModel;
		}

		public JsonNode getReadModel() {
			return readModel;
		}

		public JsonNode getProcess() {
			return process;
		}
	}
}
