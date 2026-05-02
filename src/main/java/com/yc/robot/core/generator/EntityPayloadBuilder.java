package com.yc.robot.core.generator;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Constrói JSON final de payload para operações em entidades (endpoint /e).
 *
 * Responsabilidades:
 * - Serializar Map → JSON String
 * - Construir estrutura esperada pelo persistence-crs:
 *   {
 *     "action": "CREATE|UPDATE|DELETE",
 *     "data": [
 *       {
 *         "entityName": {...}
 *       }
 *     ]
 *   }
 *
 * DIFERENÇA vs PayloadBuilder (agregados CQRS):
 * - Formato do JSON é diferente (action + data[])
 * - Não há conceito de comandos
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EntityPayloadBuilder {

	private final ObjectMapper objectMapper;

	/**
	 * Constrói payload JSON para CREATE.
	 *
	 * @param entityName Nome da entidade (ex: "cliente")
	 * @param entityData Dados da entidade (gerados pelo DataGenerator)
	 * @return JSON string
	 * @throws IllegalStateException se falhar na serialização
	 */
	public String buildCreatePayload(String entityName, Map<String, Object> entityData) {
		log.info("Construindo payload CREATE para entidade '{}'", entityName);

		try {
			// Estrutura:
			// {
			//   "action": "CREATE",
			//   "data": [
			//     {
			//       "cliente": {...}
			//     }
			//   ]
			// }
			Map<String, Object> payload = Map.of(
					"action", "CREATE",
					"data", List.of(
							Map.of(entityName, entityData)));

			String json = objectMapper.writeValueAsString(payload);

			log.info("Payload CREATE construído com sucesso: {} bytes", json.length());
			log.debug("Payload JSON:\n{}", objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload));

			return json;

		} catch (JsonProcessingException e) {
			log.error("Erro ao serializar payload CREATE para JSON: {}", e.getMessage(), e);
			throw new IllegalStateException("Falha ao construir payload CREATE JSON: " + e.getMessage(), e);
		}
	}

	/**
	 * Constrói payload JSON para UPDATE.
	 *
	 * @param entityName Nome da entidade
	 * @param id ID da entidade (Long)
	 * @param updateData Dados a atualizar (apenas campos que mudarão)
	 * @return JSON string
	 * @throws IllegalStateException se falhar na serialização
	 */
	public String buildUpdatePayload(String entityName, Long id, Map<String, Object> updateData) {
		log.info("Construindo payload UPDATE para entidade '{}' (id={})", entityName, id);

		try {
			// Adicionar id aos dados
			Map<String, Object> entityData = new java.util.LinkedHashMap<>();
			entityData.put("id", id);
			entityData.putAll(updateData);

			// Estrutura:
			// {
			//   "action": "UPDATE",
			//   "data": [
			//     {
			//       "cliente": {
			//         "id": 1,
			//         "status": "INATIVO"
			//       }
			//     }
			//   ]
			// }
			Map<String, Object> payload = Map.of(
					"action", "UPDATE",
					"data", List.of(
							Map.of(entityName, entityData)));

			String json = objectMapper.writeValueAsString(payload);

			log.info("Payload UPDATE construído com sucesso: {} bytes", json.length());
			log.debug("Payload JSON:\n{}", objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload));

			return json;

		} catch (JsonProcessingException e) {
			log.error("Erro ao serializar payload UPDATE para JSON: {}", e.getMessage(), e);
			throw new IllegalStateException("Falha ao construir payload UPDATE JSON: " + e.getMessage(), e);
		}
	}

	/**
	 * Constrói payload JSON para DELETE.
	 *
	 * @param entityName Nome da entidade
	 * @param id ID da entidade (Long)
	 * @return JSON string
	 * @throws IllegalStateException se falhar na serialização
	 */
	public String buildDeletePayload(String entityName, Long id) {
		log.info("Construindo payload DELETE para entidade '{}' (id={})", entityName, id);

		try {
			// Estrutura:
			// {
			//   "action": "DELETE",
			//   "data": [
			//     {
			//       "cliente": {
			//         "id": 1
			//       }
			//     }
			//   ]
			// }
			Map<String, Object> payload = Map.of(
					"action", "DELETE",
					"data", List.of(
							Map.of(entityName, Map.of("id", id))));

			String json = objectMapper.writeValueAsString(payload);

			log.info("Payload DELETE construído com sucesso: {} bytes", json.length());
			log.debug("Payload JSON:\n{}", objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload));

			return json;

		} catch (JsonProcessingException e) {
			log.error("Erro ao serializar payload DELETE para JSON: {}", e.getMessage(), e);
			throw new IllegalStateException("Falha ao construir payload DELETE JSON: " + e.getMessage(), e);
		}
	}

	/**
	 * Serializa Map para JSON string (método auxiliar público).
	 *
	 * @param payload Payload (Map)
	 * @return JSON string
	 * @throws IllegalStateException se falhar na serialização
	 */
	public String toJson(Map<String, Object> payload) {
		try {
			return objectMapper.writeValueAsString(payload);
		} catch (JsonProcessingException e) {
			log.error("Erro ao serializar Map para JSON: {}", e.getMessage(), e);
			throw new IllegalStateException("Falha ao serializar JSON: " + e.getMessage(), e);
		}
	}

	/**
	 * Serializa Map para JSON string (pretty-print para debug).
	 *
	 * @param payload Payload (Map)
	 * @return JSON string formatado
	 * @throws IllegalStateException se falhar na serialização
	 */
	public String toJsonPretty(Map<String, Object> payload) {
		try {
			return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
		} catch (JsonProcessingException e) {
			log.error("Erro ao serializar Map para JSON pretty: {}", e.getMessage(), e);
			throw new IllegalStateException("Falha ao serializar JSON: " + e.getMessage(), e);
		}
	}
}
