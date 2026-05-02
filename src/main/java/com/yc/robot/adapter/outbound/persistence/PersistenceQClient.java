package com.yc.robot.adapter.outbound.persistence;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Cliente genérico para consultas no persistence-q (read model).
 *
 * Funciona com QUALQUER entidade - não há nomes de entidades hardcoded.
 * Todos os métodos recebem entityName dinamicamente.
 *
 * Exemplos de uso:
 * - queryAggregate("atendimento", aggregateId, tenantId)
 * - queryAggregate("pedido", aggregateId, tenantId)
 * - queryEntities("cliente", {"id": 1}, tenantId, 1)
 * - queryEntities("prestador", {}, tenantId, 10)
 * - executeQueryFromJson("{\"cliente\": {}}", tenantId)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersistenceQClient {

	@Qualifier("persistenceQWebClient")
	private final WebClient persistenceQWebClient;

	private final AuthService authService;
	private final ObjectMapper objectMapper;

	/**
	 * Consulta um agregado por aggregateId.
	 *
	 * @param entityName Nome da entidade (ex: "atendimento", "pedido", "cliente")
	 * @param aggregateId UUID do agregado
	 * @param tenantId Tenant ID
	 * @return Dados da entidade (ou null se não encontrado)
	 */
	public Map<String, Object> queryAggregate(String entityName, String aggregateId, String tenantId) {
		log.info("Consultando agregado: entity={}, aggregateId={}", entityName, aggregateId);

		// Body dinâmico: {<entityName>: {aggregateid: <aggregateId>}}
		Map<String, Object> query = Map.of(
				entityName, Map.of("aggregateid", aggregateId));

		List<Map<String, Object>> results = executeQueryInternal(query, tenantId);

		if (results == null || results.isEmpty()) {
			log.warn("Agregado não encontrado: entity={}, aggregateId={}", entityName, aggregateId);
			return null;
		}

		Map<String, Object> result = results.get(0);
		log.debug("Agregado encontrado: entity={}, aggregateId={}, status={}",
				entityName, aggregateId, result.get("status"));

		return result;
	}

	/**
	 * Consulta entidades com filtros genéricos.
	 *
	 * @param entityName Nome da entidade
	 * @param filters Filtros (ex: {"id": 1}, {"status": "ATIVO"})
	 * @param tenantId Tenant ID
	 * @param limit Limite de resultados (null = sem limite)
	 * @return Lista de entidades
	 */
	public List<Map<String, Object>> queryEntities(
			String entityName,
			Map<String, Object> filters,
			String tenantId,
			Integer limit) {

		log.info("Consultando entidades: entity={}, filters={}, limit={}", entityName, filters, limit);

		// Body: {<entityName>: {<filters>}}
		Map<String, Object> query = Map.of(entityName, filters);

		List<Map<String, Object>> results = executeQueryInternal(query, tenantId);

		if (results == null) {
			return Collections.emptyList();
		}

		// Aplicar limite se especificado
		if (limit != null && results.size() > limit) {
			log.debug("Aplicando limite: {} de {} resultados", limit, results.size());
			return results.subList(0, limit);
		}

		log.info("Entidades encontradas: entity={}, count={}", entityName, results.size());
		return results;
	}

	/**
	 * Consulta todas as entidades disponíveis (com limite).
	 * Útil para resolver referências automaticamente.
	 *
	 * @param entityName Nome da entidade
	 * @param tenantId Tenant ID
	 * @param limit Limite de resultados
	 * @return Lista de entidades
	 */
	public List<Map<String, Object>> queryAllEntities(String entityName, String tenantId, int limit) {
		log.debug("Consultando todas as entidades: entity={}, limit={}", entityName, limit);
		return queryEntities(entityName, Collections.emptyMap(), tenantId, limit);
	}

	/**
	 * Busca entidade por ID.
	 *
	 * @param entityName Nome da entidade
	 * @param id ID da entidade (Long)
	 * @param tenantId Tenant ID
	 * @return Dados da entidade
	 * @throws IllegalStateException se entidade não encontrada
	 */
	public Map<String, Object> queryEntityById(String entityName, Long id, String tenantId) {
		log.debug("Consultando entidade por id: entity={}, id={}", entityName, id);

		List<Map<String, Object>> results = queryEntities(
				entityName,
				Map.of("id", id),
				tenantId,
				1);

		if (results.isEmpty()) {
			throw new IllegalStateException(
					"Entidade não encontrada: " + entityName + "(id=" + id + ")");
		}

		return results.get(0);
	}

	/**
	 * Executa query no persistence-q.
	 *
	 * @param query Query (Map - ex: {"pedido": {}})
	 * @param tenantId Tenant ID
	 * @return Lista de resultados (ou lista vazia em caso de erro)
	 */
	public List<Map<String, Object>> executeQuery(Map<String, Object> query, String tenantId) {
		log.info("Executando query no persistence-q: query={}, tenantId={}", query, tenantId);
		return executeQueryInternal(query, tenantId);
	}

	/**
	 * Executa query no persistence-q com payload JSON livre (String).
	 *
	 * @deprecated Use {@link #executeQuery(Map, String)} que aceita Map diretamente
	 * @param payloadJson JSON da query (ex: "{\"pedido\":{}}")
	 * @param tenantId Tenant ID
	 * @return Lista de resultados (ou lista vazia em caso de erro)
	 */
	@Deprecated
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> executeQueryFromJson(String payloadJson, String tenantId) {
		try {
			log.info("Executando query JSON no persistence-q: payload={}, tenantId={}", payloadJson, tenantId);

			// Parsear JSON string para Map
			Map<String, Object> query = objectMapper.readValue(payloadJson, Map.class);

			return executeQueryInternal(query, tenantId);

		} catch (Exception e) {
			log.error("Erro ao parsear/executar query JSON: payload={}, tenantId={}, error={}",
					payloadJson, tenantId, e.getMessage(), e);
			return Collections.emptyList();
		}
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
			log.info("URL: {}", persistenceQWebClient.mutate().build().toString());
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
