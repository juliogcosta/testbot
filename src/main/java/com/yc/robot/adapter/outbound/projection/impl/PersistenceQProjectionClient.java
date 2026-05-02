package com.yc.robot.adapter.outbound.projection.impl;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.adapter.outbound.projection.ProjectionClient;
import com.yc.robot.core.domain.client.ProjectionState;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Implementação de ProjectionClient para persistence-q (read model genérico).
 *
 * Características:
 * - 100% GENÉRICO: Funciona com qualquer entidade
 * - Endpoint: POST /
 * - Headers: Authorization (Bearer token), X-Tenant-Id
 * - Payload: JSON {<entityName>: {<filtros>}}
 * - Resposta: Array de objetos [{...}]
 *
 * API persistence-q:
 * - Campo aggregateId: "aggregateid" (minúsculo)
 * - Campo status: "status" (raiz)
 * - Metadata: loguser, logversion, logrole (mantidos no rawData)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersistenceQProjectionClient implements ProjectionClient {

	@Qualifier("persistenceQWebClient")
	private final WebClient persistenceQWebClient;

	private final AuthService authService;
	private final ObjectMapper objectMapper;

	@Value("${robot.persistence-q.base-url}")
	private String baseUrl;

	@Override
	public ProjectionState queryByAggregateId(String entityName, String aggregateId, String tenantId) {
		log.info("Consultando projeção: entity={}, aggregateId={}", entityName, aggregateId);

		// Body dinâmico: {<entityName>: {aggregateid: <aggregateId>}}
		Map<String, Object> query = Map.of(
				entityName, Map.of("aggregateid", aggregateId));

		List<Map<String, Object>> results = executeQueryInternal(query, tenantId);

		if (results == null || results.isEmpty()) {
			log.warn("Projeção não encontrada: entity={}, aggregateId={}", entityName, aggregateId);
			return null;
		}

		Map<String, Object> result = results.get(0);
		log.debug("Projeção encontrada: entity={}, aggregateId={}, status={}",
				entityName, aggregateId, result.get("status"));

		return normalizeProjection(result);
	}

	@Override
	public List<ProjectionState> query(
			String entityName,
			Map<String, Object> filters,
			String tenantId,
			Integer limit) {

		log.info("Consultando projeções: entity={}, filters={}, limit={}", entityName, filters, limit);

		// Body: {<entityName>: {<filters>}}
		Map<String, Object> query = Map.of(entityName, filters);

		List<Map<String, Object>> results = executeQueryInternal(query, tenantId);

		if (results == null) {
			return Collections.emptyList();
		}

		// Aplicar limite se especificado
		if (limit != null && results.size() > limit) {
			log.debug("Aplicando limite: {} de {} resultados", limit, results.size());
			results = results.subList(0, limit);
		}

		log.info("Projeções encontradas: entity={}, count={}", entityName, results.size());

		return results.stream()
				.map(this::normalizeProjection)
				.collect(Collectors.toList());
	}

	@Override
	public List<ProjectionState> queryAll(String entityName, String tenantId, int limit) {
		log.debug("Consultando todas as projeções: entity={}, limit={}", entityName, limit);
		return query(entityName, Collections.emptyMap(), tenantId, limit);
	}

	@Override
	public ProjectionState queryById(String entityName, Long id, String tenantId) {
		log.debug("Consultando projeção por id: entity={}, id={}", entityName, id);

		List<ProjectionState> results = query(
				entityName,
				Map.of("id", id),
				tenantId,
				1);

		if (results.isEmpty()) {
			throw new IllegalStateException(
					"Projeção não encontrada: " + entityName + "(id=" + id + ")");
		}

		return results.get(0);
	}

	@Override
	public boolean supports(String entityName) {
		// Persistence-Q é genérico - suporta qualquer entidade
		return true;
	}

	@Override
	public String getBaseUrl() {
		return baseUrl;
	}

	/**
	 * Executa query no persistence-q (método privado interno).
	 *
	 * @param query Body da query (ex: {"atendimento": {"aggregateid": "uuid"}})
	 * @param tenantId Tenant ID
	 * @return Lista de resultados (ou null em caso de erro)
	 */
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> executeQueryInternal(Map<String, Object> query, String tenantId) {
		try {
			String token = getCurrentToken();
			log.info("=== ENVIANDO QUERY PARA PERSISTENCE-Q ===");
			log.info("URL: {}", baseUrl);
			log.info("Query: {}", query);
			log.info("TenantId: {}", tenantId);
			log.info("Token (primeiros 20 chars): {}", token.substring(0, Math.min(20, token.length())));

			Mono<List> responseMono = persistenceQWebClient
					.post()
					.uri("/")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.header("Content-Type", "application/json")
					.bodyValue(query)
					.retrieve()
					.bodyToMono(List.class);

			List<Map<String, Object>> results = (List<Map<String, Object>>) responseMono.block();

			log.info("=== RESPOSTA DO PERSISTENCE-Q ===");
			log.info("Resultados: {} entidades", results != null ? results.size() : 0);
			if (results != null && !results.isEmpty()) {
				log.info("Primeira entidade: {}", results.get(0));
			}
			return results;

		} catch (Exception e) {
			log.error("=== ERRO AO EXECUTAR QUERY NO PERSISTENCE-Q ===");
			log.error("Query: {}", query);
			log.error("TenantId: {}", tenantId);
			log.error("Erro: {}", e.getMessage(), e);
			return Collections.emptyList();
		}
	}

	/**
	 * Normaliza resultado do persistence-q para ProjectionState.
	 *
	 * Persistence-Q retorna:
	 * - Campo aggregateId: "aggregateid" (minúsculo)
	 * - Campo status: "status" (raiz)
	 *
	 * @param rawData Dados brutos do persistence-q
	 * @return ProjectionState normalizado
	 */
	private ProjectionState normalizeProjection(Map<String, Object> rawData) {
		// Extrair aggregateId (normalizar aggregateid → aggregateId)
		String aggregateId = extractAggregateId(rawData);

		// Extrair status
		String status = extractStatus(rawData);

		return ProjectionState.builder()
				.aggregateId(aggregateId)
				.status(status)
				.rawData(rawData)
				.build();
	}

	/**
	 * Extrai aggregateId normalizando nomenclatura.
	 *
	 * Persistence-Q usa "aggregateid" (minúsculo), mas normalizamos para "aggregateId".
	 */
	private String extractAggregateId(Map<String, Object> rawData) {
		Object aggIdObj = rawData.get("aggregateid");
		if (aggIdObj != null) {
			return aggIdObj.toString();
		}

		// Fallback: tentar "aggregateId" (case-sensitive)
		aggIdObj = rawData.get("aggregateId");
		if (aggIdObj != null) {
			return aggIdObj.toString();
		}

		// Fallback: tentar "id" (algumas projeções podem usar apenas id)
		aggIdObj = rawData.get("id");
		if (aggIdObj != null) {
			log.debug("Campo 'aggregateid' não encontrado, usando 'id': {}", aggIdObj);
			return aggIdObj.toString();
		}

		log.warn("Nenhum campo de aggregateId encontrado em: {}", rawData.keySet());
		return null;
	}

	/**
	 * Extrai status da projeção.
	 */
	private String extractStatus(Map<String, Object> rawData) {
		Object statusObj = rawData.get("status");
		if (statusObj == null) {
			log.debug("Campo 'status' ausente na projeção: {}", rawData.keySet());
			return null;
		}
		return statusObj.toString();
	}

	/**
	 * Retorna token de autenticação atual.
	 */
	private String getCurrentToken() {
		if (!authService.isAuthenticated()) {
			throw new IllegalStateException(
					"Usuário não autenticado. Faça login primeiro usando POST /auth/login");
		}
		return authService.getCurrentToken();
	}
}
