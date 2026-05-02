package com.yc.robot.core.query;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.yc.robot.adapter.outbound.persistence.PersistenceQClient;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Orquestrador de execução de queries no persistence-q.
 *
 * Responsabilidades:
 * - Executar queries e coletar resultados
 * - Calcular métricas (tempo de execução, contagem de resultados)
 * - Retornar relatório estruturado
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EntityQueryExecutor {

	private final PersistenceQClient persistenceQClient;
	private final EntityQueryBuilder queryBuilder;

	/**
	 * Executa query com payload informado manualmente.
	 *
	 * @param queryPayload Payload da query (Map)
	 * @param tenantId Tenant ID
	 * @return Relatório de execução
	 */
	public Map<String, Object> executeQuery(Map<String, Object> queryPayload, String tenantId) {
		log.info("Executando query: payload={}, tenantId={}", queryPayload, tenantId);

		Instant startTime = Instant.now();

		try {
			// Validar payload
			queryBuilder.validateQuery(queryPayload);

			// Executar query
			List<Map<String, Object>> results = persistenceQClient.executeQuery(queryPayload, tenantId);

			Instant endTime = Instant.now();
			long durationMs = endTime.toEpochMilli() - startTime.toEpochMilli();

			// Montar relatório de sucesso
			Map<String, Object> report = new LinkedHashMap<>();
			report.put("status", "SUCCESS");
			report.put("queryPayload", queryPayload);
			report.put("tenantId", tenantId);
			report.put("resultCount", results != null ? results.size() : 0);
			report.put("results", results);
			report.put("executionTime", durationMs + "ms");
			report.put("executedAt", startTime.toString());

			log.info("Query executada com sucesso: {} resultados em {}ms", results != null ? results.size() : 0,
					durationMs);

			return report;

		} catch (Exception e) {
			Instant endTime = Instant.now();
			long durationMs = endTime.toEpochMilli() - startTime.toEpochMilli();

			log.error("Erro ao executar query: payload={}, tenantId={}, error={}",
					queryPayload, tenantId, e.getMessage(), e);

			// Montar relatório de erro
			Map<String, Object> report = new LinkedHashMap<>();
			report.put("status", "ERROR");
			report.put("queryPayload", queryPayload);
			report.put("tenantId", tenantId);
			report.put("error", e.getMessage());
			report.put("errorType", e.getClass().getSimpleName());
			report.put("executionTime", durationMs + "ms");
			report.put("executedAt", startTime.toString());

			return report;
		}
	}

	/**
	 * Executa query construída dinamicamente (entidade + filtros).
	 *
	 * @param entityName Nome da entidade
	 * @param filters Filtros
	 * @param tenantId Tenant ID
	 * @return Relatório de execução
	 */
	public Map<String, Object> executeQuery(String entityName, Map<String, Object> filters, String tenantId) {
		log.info("Executando query construída: entity={}, filters={}, tenantId={}", entityName, filters, tenantId);

		// Construir payload
		Map<String, Object> queryPayload = queryBuilder.buildQuery(entityName, filters);

		// Executar
		return executeQuery(queryPayload, tenantId);
	}

	/**
	 * Gera preview da query (sem executar).
	 *
	 * @param queryPayload Payload da query (Map)
	 * @param tenantId Tenant ID
	 * @return Preview com detalhes da requisição HTTP
	 */
	public Map<String, Object> previewQuery(Map<String, Object> queryPayload, String tenantId) {
		log.info("Gerando preview de query: payload={}, tenantId={}", queryPayload, tenantId);

		try {
			// Validar payload
			queryBuilder.validateQuery(queryPayload);

			// Validar autenticação (necessário para mostrar token no preview)
			String tokenInfo;
			try {
				// Tenta validar se há token disponível
				persistenceQClient.executeQuery(Map.of("__validation__", Map.of()), tenantId);
				tokenInfo = "<obtido via AuthService.getCurrentToken()>";
			} catch (IllegalStateException e) {
				if (e.getMessage().contains("não autenticado")) {
					tokenInfo = "<NÃO AUTENTICADO - faça login via POST /auth/login>";
				} else {
					tokenInfo = "<obtido via AuthService.getCurrentToken()>";
				}
			} catch (Exception e) {
				// Outros erros são ignorados (validação sintática apenas)
				tokenInfo = "<obtido via AuthService.getCurrentToken()>";
			}

			// Montar preview
			Map<String, Object> preview = new LinkedHashMap<>();
			preview.put("mode", "PREVIEW");
			preview.put("description", "Query NÃO será executada - apenas visualização");
			preview.put("authenticationRequired", true);
			preview.put("authenticationMethod", "POST /auth/login com username/password");

			// Detalhes da requisição HTTP
			Map<String, Object> httpRequest = new LinkedHashMap<>();
			httpRequest.put("method", "POST");
			httpRequest.put("url", "http://localhost:8055/");
			httpRequest.put("headers", Map.of(
					"Content-Type", "application/json",
					"Authorization", "Bearer " + tokenInfo,
					"X-Tenant-Id", tenantId));
			httpRequest.put("body", queryPayload);

			preview.put("httpRequest", httpRequest);
			preview.put("tenantId", tenantId);

			log.info("Preview de query gerado com sucesso");

			return preview;

		} catch (Exception e) {
			log.error("Erro ao gerar preview de query: payload={}, tenantId={}, error={}",
					queryPayload, tenantId, e.getMessage(), e);

			Map<String, Object> errorPreview = new LinkedHashMap<>();
			errorPreview.put("mode", "PREVIEW");
			errorPreview.put("status", "ERROR");
			errorPreview.put("error", e.getMessage());
			errorPreview.put("errorType", e.getClass().getSimpleName());

			return errorPreview;
		}
	}

	/**
	 * Gera preview de query construída dinamicamente.
	 *
	 * @param entityName Nome da entidade
	 * @param filters Filtros
	 * @param tenantId Tenant ID
	 * @return Preview
	 */
	public Map<String, Object> previewQuery(String entityName, Map<String, Object> filters, String tenantId) {
		log.info("Gerando preview de query construída: entity={}, filters={}, tenantId={}", entityName, filters,
				tenantId);

		// Construir payload
		Map<String, Object> queryPayload = queryBuilder.buildQuery(entityName, filters);

		// Gerar preview
		return previewQuery(queryPayload, tenantId);
	}
}
