package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.yc.robot.core.query.EntityQueryExecutor;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para consultas de entidades no persistence-q.
 *
 * Endpoints:
 * - POST /entities/queries/preview - Preview da query (sem executar)
 * - POST /entities/queries/execute - Executa query e retorna resultados
 *
 * Exemplo de uso:
 *
 * 1. Preview de query manual:
 * POST /entities/queries/preview
 * {
 *   "tenantId": "d076f934-bc70-329c-b91a-a8828699a93a",
 *   "queryPayload": {"pedido": {}}
 * }
 *
 * 2. Executar query manual:
 * POST /entities/queries/execute
 * {
 *   "tenantId": "d076f934-bc70-329c-b91a-a8828699a93a",
 *   "queryPayload": {"pedido": {"status": "CONFIRMADO"}}
 * }
 *
 * 3. Executar query construída:
 * POST /entities/queries/execute
 * {
 *   "tenantId": "d076f934-bc70-329c-b91a-a8828699a93a",
 *   "entityName": "pedido",
 *   "filters": {"status": "CONFIRMADO", "clienteId": 1}
 * }
 */
@Slf4j
@RestController
@RequestMapping("/entities/queries")
@RequiredArgsConstructor
public class EntityQueryController {

	private final EntityQueryExecutor queryExecutor;

	/**
	 * Preview de query (sem executar).
	 *
	 * POST /entities/queries/preview
	 * Body: {
	 *   "tenantId": "...",
	 *   "queryPayload": {"pedido": {}}  // OU entityName + filters
	 * }
	 *
	 * @param request DTO de requisição
	 * @return Preview da query
	 */
	@PostMapping("/preview")
	public ResponseEntity<Map<String, Object>> previewQuery(@RequestBody QueryRequest request) {
		log.info("POST /entities/queries/preview: tenantId={}, queryPayload={}, entityName={}, filters={}",
				request.getTenantId(), request.getQueryPayload(), request.getEntityName(), request.getFilters());

		try {
			// Validar request
			validateRequest(request);

			Map<String, Object> preview;

			// Caso 1: Query manual (payload JSON informado)
			if (request.getQueryPayload() != null && !request.getQueryPayload().isEmpty()) {
				preview = queryExecutor.previewQuery(request.getQueryPayload(), request.getTenantId());

			// Caso 2: Query construída (entityName + filters)
			} else if (request.getEntityName() != null && !request.getEntityName().isBlank()) {
				preview = queryExecutor.previewQuery(
						request.getEntityName(),
						request.getFilters(),
						request.getTenantId());

			} else {
				throw new IllegalArgumentException(
						"Informe 'queryPayload' (query manual) OU 'entityName' (query construída)");
			}

			return ResponseEntity.ok(preview);

		} catch (IllegalArgumentException e) {
			log.error("Erro de validação no preview de query: {}", e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado no preview de query: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Executa query e retorna resultados.
	 *
	 * POST /entities/queries/execute
	 * Body: {
	 *   "tenantId": "...",
	 *   "queryPayload": {"pedido": {}}  // OU entityName + filters
	 * }
	 *
	 * @param request DTO de requisição
	 * @return Resultados da query
	 */
	@PostMapping("/execute")
	public ResponseEntity<Map<String, Object>> executeQuery(@RequestBody QueryRequest request) {
		log.info("POST /entities/queries/execute: tenantId={}, queryPayload={}, entityName={}, filters={}",
				request.getTenantId(), request.getQueryPayload(), request.getEntityName(), request.getFilters());

		try {
			// Validar request
			validateRequest(request);

			Map<String, Object> result;

			// Caso 1: Query manual (payload JSON informado)
			if (request.getQueryPayload() != null && !request.getQueryPayload().isEmpty()) {
				result = queryExecutor.executeQuery(request.getQueryPayload(), request.getTenantId());

			// Caso 2: Query construída (entityName + filters)
			} else if (request.getEntityName() != null && !request.getEntityName().isBlank()) {
				result = queryExecutor.executeQuery(
						request.getEntityName(),
						request.getFilters(),
						request.getTenantId());

			} else {
				throw new IllegalArgumentException(
						"Informe 'queryPayload' (query manual) OU 'entityName' (query construída)");
			}

			return ResponseEntity.ok(result);

		} catch (IllegalArgumentException e) {
			log.error("Erro de validação na execução de query: {}", e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado na execução de query: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Valida request de query.
	 */
	private void validateRequest(QueryRequest request) {
		if (request.getTenantId() == null || request.getTenantId().isBlank()) {
			throw new IllegalArgumentException("tenantId é obrigatório");
		}

		// Deve informar OU queryPayload OU entityName
		boolean hasQueryPayload = request.getQueryPayload() != null && !request.getQueryPayload().isEmpty();
		boolean hasEntityName = request.getEntityName() != null && !request.getEntityName().isBlank();

		if (!hasQueryPayload && !hasEntityName) {
			throw new IllegalArgumentException(
					"Informe 'queryPayload' (query manual) OU 'entityName' (query construída)");
		}

		if (hasQueryPayload && hasEntityName) {
			throw new IllegalArgumentException(
					"Informe APENAS 'queryPayload' OU 'entityName', não ambos");
		}
	}

	// ==================== DTOs ====================

	/**
	 * DTO para requisição de query.
	 */
	@Data
	public static class QueryRequest {
		/**
		 * Tenant ID (obrigatório).
		 */
		private String tenantId;

		/**
		 * Payload JSON da query (manual).
		 * Exemplo: {"pedido": {}}
		 *
		 * OU informe entityName + filters (query construída).
		 */
		private Map<String, Object> queryPayload;

		/**
		 * Nome da entidade (query construída).
		 * Exemplo: "pedido"
		 *
		 * Usado quando não informa queryPayload.
		 */
		private String entityName;

		/**
		 * Filtros (query construída).
		 * Exemplo: {"status": "CONFIRMADO", "clienteId": 1}
		 *
		 * Pode ser vazio/null para buscar todos os registros.
		 */
		private Map<String, Object> filters;
	}
}
