package com.yc.robot.core.query;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Construtor de queries para persistence-q.
 *
 * Converte especificações de query (entidade + filtros) em payload JSON
 * válido para envio ao persistence-q.
 *
 * Formato do payload:
 * {"<entityName>": {<filtros>}}
 *
 * Exemplos:
 * - {"pedido": {}} - todos os pedidos
 * - {"pedido": {"id": 1}} - pedido com id=1
 * - {"pedido": {"status": "CONFIRMADO"}} - pedidos confirmados
 * - {"cliente": {"docfiscal.numero": "12345678901"}} - cliente por CPF
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EntityQueryBuilder {

	private final ObjectMapper objectMapper;

	/**
	 * Constrói payload de query (Map).
	 *
	 * @param entityName Nome da entidade
	 * @param filters Filtros (pode ser vazio para buscar todos)
	 * @return Payload (Map)
	 */
	public Map<String, Object> buildQuery(String entityName, Map<String, Object> filters) {
		log.debug("Construindo query: entity={}, filters={}", entityName, filters);

		// Garantir que filters não é null
		Map<String, Object> safeFilters = (filters != null) ? filters : new LinkedHashMap<>();

		// Construir payload: {<entityName>: {<filters>}}
		Map<String, Object> payload = Map.of(entityName, safeFilters);

		log.info("Query payload construído: {}", payload);
		return payload;
	}

	/**
	 * Constrói payload JSON (String) para query de entidade.
	 *
	 * @deprecated Use {@link #buildQuery(String, Map)} que retorna Map
	 * @param entityName Nome da entidade
	 * @param filters Filtros (pode ser vazio para buscar todos)
	 * @return Payload JSON (String)
	 */
	@Deprecated
	public String buildQueryPayload(String entityName, Map<String, Object> filters) {
		Map<String, Object> query = buildQuery(entityName, filters);

		try {
			String payloadJson = objectMapper.writeValueAsString(query);
			log.info("Query payload JSON construído: {}", payloadJson);
			return payloadJson;

		} catch (JsonProcessingException e) {
			log.error("Erro ao serializar query payload: entity={}, filters={}, error={}",
					entityName, filters, e.getMessage(), e);
			throw new IllegalStateException("Erro ao construir query JSON: " + e.getMessage(), e);
		}
	}

	/**
	 * Constrói query para buscar todos os registros de uma entidade.
	 *
	 * @param entityName Nome da entidade
	 * @return Payload JSON (String)
	 */
	public String buildQueryAll(String entityName) {
		return buildQueryPayload(entityName, Map.of());
	}

	/**
	 * Constrói query para buscar entidade por ID.
	 *
	 * @param entityName Nome da entidade
	 * @param id ID da entidade
	 * @return Payload JSON (String)
	 */
	public String buildQueryById(String entityName, Long id) {
		return buildQueryPayload(entityName, Map.of("id", id));
	}

	/**
	 * Constrói query para buscar entidade por aggregateId.
	 *
	 * @param entityName Nome da entidade
	 * @param aggregateId UUID do agregado
	 * @return Payload JSON (String)
	 */
	public String buildQueryByAggregateId(String entityName, String aggregateId) {
		return buildQueryPayload(entityName, Map.of("aggregateid", aggregateId));
	}

	/**
	 * Valida se payload de query (Map) é válido.
	 *
	 * @param queryPayload Payload informado pelo usuário
	 * @return true se válido
	 * @throws IllegalArgumentException se inválido
	 */
	public boolean validateQuery(Map<String, Object> queryPayload) {
		if (queryPayload == null || queryPayload.isEmpty()) {
			throw new IllegalArgumentException("Query payload vazio - deve conter pelo menos uma entidade");
		}

		log.debug("Query payload validado com sucesso: {}", queryPayload);
		return true;
	}

	/**
	 * Valida se payload JSON (String) informado manualmente é válido.
	 *
	 * @deprecated Use {@link #validateQuery(Map)} que valida Map diretamente
	 * @param payloadJson Payload JSON informado pelo usuário
	 * @return true se válido
	 * @throws IllegalArgumentException se inválido
	 */
	@Deprecated
	public boolean validateQueryPayload(String payloadJson) {
		try {
			// Tentar parsear para validar sintaxe JSON
			Map<?, ?> parsed = objectMapper.readValue(payloadJson, Map.class);

			// Validar usando método principal
			return validateQuery((Map<String, Object>) parsed);

		} catch (JsonProcessingException e) {
			log.error("Query payload inválido: {}, error={}", payloadJson, e.getMessage());
			throw new IllegalArgumentException("JSON inválido: " + e.getMessage(), e);
		}
	}
}
