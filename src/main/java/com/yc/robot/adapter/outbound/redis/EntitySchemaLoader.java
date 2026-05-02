package com.yc.robot.adapter.outbound.redis;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Carrega schema de entidades do Redis.
 *
 * Chave Redis: ENGINE:persistence:{APP-NAME}:{tenantId}
 * Exemplo: ENGINE:persistence:SETUP-TO:38d3c643-4e7f-379b-88bd-8e450e40961c
 *
 * Estrutura JSON:
 * {
 *   "schema": {
 *     "name": "nome-do-schema",
 *     "entities": {
 *       "cliente": {...},
 *       "prestador": {...}
 *     }
 *   }
 * }
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EntitySchemaLoader {

	private final RedisTemplate<String, String> redisTemplate;
	private final ObjectMapper objectMapper;

	/**
	 * Carrega schema de entidades do Redis.
	 *
	 * @param schemaKey Chave Redis (ex: ENGINE:persistence:SETUP-TO:38d3c643-4e7f-379b-88bd-8e450e40961c)
	 * @return JsonNode com schema completo ou null se não encontrado
	 * @throws RuntimeException se erro ao parsear JSON
	 */
	public JsonNode loadEntitySchema(String schemaKey) {
		log.info("Carregando entity schema do Redis: {}", schemaKey);

		try {
			String jsonString = redisTemplate.opsForValue().get(schemaKey);

			if (jsonString == null || jsonString.isBlank()) {
				log.warn("Schema não encontrado no Redis: {}", schemaKey);
				return null;
			}

			log.debug("Schema carregado do Redis: {} bytes", jsonString.length());

			// Parsear JSON
			JsonNode jsonNode = objectMapper.readTree(jsonString);

			log.info("Entity schema parseado com sucesso: {}", schemaKey);
			return jsonNode;

		} catch (Exception e) {
			log.error("Erro ao carregar/parsear entity schema do Redis: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao carregar entity schema: " + e.getMessage(), e);
		}
	}

	/**
	 * Verifica se chave existe no Redis.
	 *
	 * @param schemaKey Chave Redis
	 * @return true se chave existe
	 */
	public boolean exists(String schemaKey) {
		try {
			Boolean exists = redisTemplate.hasKey(schemaKey);
			return exists != null && exists;
		} catch (Exception e) {
			log.error("Erro ao verificar existência de chave no Redis: {}", e.getMessage(), e);
			return false;
		}
	}
}
