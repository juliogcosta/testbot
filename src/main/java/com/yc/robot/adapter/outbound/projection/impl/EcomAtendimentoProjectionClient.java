package com.yc.robot.adapter.outbound.projection.impl;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.adapter.outbound.projection.ProjectionClient;
import com.yc.robot.core.domain.client.ProjectionState;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Implementação de ProjectionClient para ecom.atendimento.projection (read model específico).
 *
 * Características:
 * - ESPECÍFICO: Suporta apenas entidade "atendimento"
 * - Endpoints:
 *   - GET /api/projection/atendimento/{aggregateId}
 *   - GET /api/projection/atendimento/protocolo/{protocolo}
 * - Resposta: Objeto único {...} (NÃO array)
 * - Campos JSON como strings: cliente, veiculo, servico, prestador, base, origem, destino, items
 *
 * API ecom.atendimento.projection:
 * - Retorna: {"id": 1, "aggregateId": "uuid", "status": "...", "cliente": "{...}", ...}
 * - Campos JSON parseados automaticamente para Map (facilita payload building)
 * - HTTP 404 se aggregateId/protocolo não encontrado
 *
 * Diferenças vs Persistence-Q:
 * - GET (path param) vs POST (body JSON)
 * - Objeto único vs array
 * - Campos JSON como strings (parseados aqui)
 * - Suporta query por aggregateId e protocolo (não suporta filtros genéricos)
 */
@Slf4j
@Component
@Order(1) // Prioridade sobre PersistenceQProjectionClient (genérico)
@ConditionalOnProperty(name = "robot.ecom-atendimento-projection.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class EcomAtendimentoProjectionClient implements ProjectionClient {

	@Qualifier("ecomAtendimentoProjectionWebClient")
	private final WebClient ecomAtendimentoProjectionWebClient;

	private final ObjectMapper objectMapper;
	private final AuthService authService;

	@Value("${robot.ecom-atendimento-projection.base-url}")
	private String baseUrl;

	private static final String ENTITY_NAME = "atendimento";

	// Campos que são retornados como strings JSON e precisam ser parseados
	private static final List<String> JSON_STRING_FIELDS = List.of(
			"cliente", "veiculo", "servico", "prestador", "base", "origem", "destino", "items");

	@Override
	public ProjectionState queryByAggregateId(String entityName, String aggregateId, String tenantId) {
		log.info("Consultando projeção ecom.atendimento: aggregateId={}", aggregateId);

		String uri = "/api/projection/atendimento/" + aggregateId;

		try {
			String token = authService.getCurrentToken();
			if (token == null) {
				throw new IllegalStateException("Token de autenticação não disponível. Execute POST /auth/obtain-token primeiro.");
			}

			@SuppressWarnings("unchecked")
			Mono<Map> responseMono = ecomAtendimentoProjectionWebClient
					.get()
					.uri(uri)
					.header("Content-Type", "application/json")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.bodyToMono(Map.class);

			@SuppressWarnings("unchecked")
			Map<String, Object> response = responseMono.block();

			if (response == null) {
				log.warn("Projeção não encontrada: aggregateId={}", aggregateId);
				return null;
			}

			log.debug("Projeção encontrada: aggregateId={}, status={}", aggregateId, response.get("status"));

			// Parsear campos JSON strings para Map
			Map<String, Object> parsedResponse = parseJsonFields(response);

			return normalizeProjection(parsedResponse);

		} catch (WebClientResponseException.NotFound e) {
			log.warn("Projeção não encontrada (HTTP 404): aggregateId={}", aggregateId);
			return null;

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao consultar projeção {}: {} - {}",
					aggregateId, e.getStatusCode(), e.getResponseBodyAsString());

			// Não lançar exceção - retornar null (consistente com comportamento de read model)
			return null;

		} catch (Exception e) {
			log.error("Erro ao consultar projeção {}: {}", aggregateId, e.getMessage(), e);
			return null;
		}
	}

	/**
	 * Consulta projeção por protocolo.
	 *
	 * Endpoint: GET /api/projection/atendimento/protocolo/{protocolo}
	 * Usado por AggregateCreationPoller após comando assíncrono via Maestro.
	 *
	 * @param protocolo Protocolo (UUID) gerado no comando de criação
	 * @param tenantId Tenant ID
	 * @return ProjectionState ou null se não encontrado
	 */
	public ProjectionState queryByProtocolo(String protocolo, String tenantId) {
		log.info("Consultando projeção ecom.atendimento por protocolo: protocolo={}", protocolo);

		String uri = "/api/projection/atendimento/protocolo/" + protocolo;

		try {
			String token = authService.getCurrentToken();
			if (token == null) {
				throw new IllegalStateException("Token de autenticação não disponível. Execute POST /auth/obtain-token primeiro.");
			}

			@SuppressWarnings("unchecked")
			Mono<Map> responseMono = ecomAtendimentoProjectionWebClient
					.get()
					.uri(uri)
					.header("Content-Type", "application/json")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.bodyToMono(Map.class);

			@SuppressWarnings("unchecked")
			Map<String, Object> response = responseMono.block();

			if (response == null) {
				log.debug("Projeção não encontrada: protocolo={}", protocolo);
				return null;
			}

			log.debug("Projeção encontrada: protocolo={}, aggregateId={}, status={}",
					protocolo, response.get("aggregateId"), response.get("status"));

			// Parsear campos JSON strings para Map
			Map<String, Object> parsedResponse = parseJsonFields(response);

			return normalizeProjection(parsedResponse);

		} catch (WebClientResponseException.NotFound e) {
			log.debug("Projeção não encontrada (HTTP 404): protocolo={}", protocolo);
			return null;

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao consultar projeção por protocolo {}: {} - {}",
					protocolo, e.getStatusCode(), e.getResponseBodyAsString());
			return null;

		} catch (Exception e) {
			log.error("Erro ao consultar projeção por protocolo {}: {}", protocolo, e.getMessage(), e);
			return null;
		}
	}

	@Override
	public List<ProjectionState> query(
			String entityName,
			Map<String, Object> filters,
			String tenantId,
			Integer limit) {

		// Suporta query por aggregateId
		if (filters.containsKey("aggregateid") || filters.containsKey("aggregateId")) {
			String aggregateId = filters.getOrDefault("aggregateid", filters.get("aggregateId")).toString();
			log.debug("Query por aggregateId: {}", aggregateId);
			ProjectionState result = queryByAggregateId(entityName, aggregateId, tenantId);
			return result != null ? List.of(result) : Collections.emptyList();
		}

		// Suporta query por protocolo (usado por AggregateCreationPoller após comando Maestro)
		if (filters.containsKey("protocolo")) {
			String protocolo = filters.get("protocolo").toString();
			log.debug("Query por protocolo: {}", protocolo);
			ProjectionState result = queryByProtocolo(protocolo, tenantId);
			return result != null ? List.of(result) : Collections.emptyList();
		}

		log.warn("query() com filtros genéricos NÃO suportado por EcomAtendimentoProjectionClient");
		log.warn("Use queryByAggregateId(), queryByProtocolo() ou PersistenceQProjectionClient");
		log.warn("Filtros fornecidos: {}", filters.keySet());
		return Collections.emptyList();
	}

	@Override
	public List<ProjectionState> queryAll(String entityName, String tenantId, int limit) {
		log.warn("queryAll() NÃO suportado por EcomAtendimentoProjectionClient");
		log.warn("Use PersistenceQProjectionClient para queries genéricas");
		return Collections.emptyList();
	}

	@Override
	public ProjectionState queryById(String entityName, Long id, String tenantId) {
		log.warn("queryById() com id numérico NÃO suportado por EcomAtendimentoProjectionClient");
		log.warn("Use queryByAggregateId() com UUID ou PersistenceQProjectionClient");
		throw new UnsupportedOperationException(
				"EcomAtendimentoProjectionClient não suporta query por id numérico. Use queryByAggregateId() com UUID.");
	}

	@Override
	public boolean supports(String entityName) {
		boolean supported = ENTITY_NAME.equalsIgnoreCase(entityName);
		log.debug("EcomAtendimentoProjectionClient.supports({}) = {}", entityName, supported);
		return supported;
	}

	@Override
	public String getBaseUrl() {
		return baseUrl;
	}

	/**
	 * Parseia campos JSON strings para Map.
	 *
	 * ecom.atendimento.projection retorna campos como strings JSON:
	 * - "cliente": "{\"id\":1,\"nome\":\"João\",...}"
	 * - "items": "[{\"nome\":\"Quilometragem\",...}]"
	 *
	 * Parseamos para facilitar uso em payload building e resolvers.
	 *
	 * @param rawData Dados brutos do ecom.atendimento.projection
	 * @return Dados com campos JSON parseados
	 */
	@SuppressWarnings("unchecked")
	private Map<String, Object> parseJsonFields(Map<String, Object> rawData) {
		for (String field : JSON_STRING_FIELDS) {
			Object value = rawData.get(field);

			if (value instanceof String) {
				String jsonString = (String) value;

				// Skip se string vazia ou null
				if (jsonString == null || jsonString.isBlank() || "null".equals(jsonString)) {
					log.debug("Campo '{}' é null/vazio - pulando parse", field);
					continue;
				}

				try {
					// Tentar parsear como Map
					Object parsed = objectMapper.readValue(jsonString, Object.class);
					rawData.put(field, parsed);
					log.debug("Campo '{}' parseado de JSON string para {}", field, parsed.getClass().getSimpleName());

				} catch (JsonProcessingException e) {
					log.warn("Erro ao parsear campo '{}' como JSON: {} - mantendo como string", field, e.getMessage());
					// Manter como string se falhar parse
				}
			}
		}

		return rawData;
	}

	/**
	 * Normaliza resultado do ecom.atendimento.projection para ProjectionState.
	 *
	 * ecom.atendimento.projection retorna:
	 * - Campo aggregateId: "aggregateId" (raiz)
	 * - Campo status: "status" (raiz)
	 *
	 * @param rawData Dados brutos (já com campos JSON parseados)
	 * @return ProjectionState normalizado
	 */
	private ProjectionState normalizeProjection(Map<String, Object> rawData) {
		// Extrair aggregateId
		String aggregateId = extractAggregateId(rawData);

		// Extrair status (já converte para lowercase)
		String status = extractStatus(rawData);

		// IMPORTANTE: Normalizar 'status' no rawData para lowercase (compatibilidade com EventualConsistencyValidator)
		if (status != null && rawData.containsKey("status")) {
			rawData.put("status", status);
			log.debug("Campo 'status' normalizado para lowercase no rawData: {}", status);
		}

		return ProjectionState.builder()
				.aggregateId(aggregateId)
				.status(status)
				.rawData(rawData)
				.build();
	}

	/**
	 * Extrai aggregateId.
	 *
	 * ecom.atendimento.projection usa "aggregateId" (camelCase) na raiz.
	 */
	private String extractAggregateId(Map<String, Object> rawData) {
		Object aggIdObj = rawData.get("aggregateId");
		if (aggIdObj != null) {
			return aggIdObj.toString();
		}

		log.warn("Campo 'aggregateId' não encontrado em: {}", rawData.keySet());
		return null;
	}

	/**
	 * Extrai status e converte para lowercase para comparação consistente.
	 */
	private String extractStatus(Map<String, Object> rawData) {
		Object statusObj = rawData.get("status");
		if (statusObj == null) {
			log.debug("Campo 'status' ausente na projeção: {}", rawData.keySet());
			return null;
		}
		return statusObj.toString().toLowerCase();
	}
}
