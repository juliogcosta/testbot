package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.config.ApplicationProperties;
import com.yc.robot.core.domain.entity.EntityDefinition;
import com.yc.robot.core.generator.DataGenerator;
import com.yc.robot.core.generator.EntityPayloadBuilder;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.repository.VirtualEntityRepository;
import com.yc.robot.core.service.AuthService;
import com.yc.robot.core.service.EntityOperationExecutor;
import com.yc.robot.core.service.EntitySchemaService;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
@RequestMapping("/entities")
@RequiredArgsConstructor
public class EntityController {

	private final EntitySchemaService schemaService;
	private final EntityOperationExecutor executor;
	private final DataGenerator dataGenerator;
	private final EntityPayloadBuilder payloadBuilder;
	private final VirtualEntityRepository virtualEntityRepo;
	private final AuthService authService;
	private final ApplicationProperties properties;

	@PostMapping("/schemas/load")
	public ResponseEntity<Map<String, Object>> loadSchema(@RequestBody SchemaLoadRequest request) {
		log.info("POST /entities/schemas/load: schemaKey={}, tenantId={}", request.getSchemaKey(),
				request.getTenantId());

		try {
			schemaService.loadSchema(request.getSchemaKey(), request.getTenantId());

			Map<String, Object> response = new HashMap<>();
			response.put("status", "LOADED");
			response.put("schemaName", schemaService.getCurrentSchema().getSchemaName());
			response.put("tenantId", request.getTenantId());
			response.put("entities", schemaService.getEntityNames());

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao carregar schema: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.BAD_REQUEST)
					.body(Map.of("status", "ERROR", "message", e.getMessage()));
		}
	}

	@GetMapping("/schemas/info")
	public ResponseEntity<Map<String, Object>> getSchemaInfo() {
		log.info("GET /entities/schemas/info");
		return ResponseEntity.ok(schemaService.getLoadInfo());
	}

	@PostMapping("/{entityName}/create")
	public ResponseEntity<Map<String, Object>> create(
			@PathVariable String entityName,
			@RequestBody EntityOperationRequest request) {

		log.info("POST /entities/{}/create: virtualId={}, mode={}", entityName, request.getVirtualId(),
				request.getMode());

		try {
			validateRequest(request);

			GenerationContext context = GenerationContext.builder()
					.virtualId(request.getVirtualId())
					.tenantId(request.getTenantId())
					.deterministicMode(true)
					.strictMode(true)
					.build();

			Map<String, Object> result = executor.executeCreate(request.getVirtualId(), entityName, context);
			return ResponseEntity.status(HttpStatus.CREATED).body(result);

		} catch (Exception e) {
			log.error("Erro ao criar entidade: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.BAD_REQUEST)
					.body(Map.of("status", "ERROR", "message", e.getMessage()));
		}
	}

	@PostMapping("/{entityName}/update")
	public ResponseEntity<Map<String, Object>> update(
			@PathVariable String entityName,
			@RequestBody EntityUpdateRequest request) {

		log.info("POST /entities/{}/update: virtualId={}", entityName, request.getVirtualId());

		try {
			validateRequest(request);

			GenerationContext context = GenerationContext.builder()
					.virtualId(request.getVirtualId())
					.tenantId(request.getTenantId())
					.build();

			Map<String, Object> result = executor.executeUpdate(request.getVirtualId(), entityName, request.getData(),
					context);
			return ResponseEntity.ok(result);

		} catch (Exception e) {
			log.error("Erro ao atualizar entidade: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.BAD_REQUEST)
					.body(Map.of("status", "ERROR", "message", e.getMessage()));
		}
	}

	@PostMapping("/{entityName}/delete")
	public ResponseEntity<Map<String, Object>> delete(
			@PathVariable String entityName,
			@RequestBody EntityOperationRequest request) {

		log.info("POST /entities/{}/delete: virtualId={}", entityName, request.getVirtualId());

		try {
			validateRequest(request);

			GenerationContext context = GenerationContext.builder()
					.virtualId(request.getVirtualId())
					.tenantId(request.getTenantId())
					.build();

			Map<String, Object> result = executor.executeDelete(request.getVirtualId(), entityName, context);
			return ResponseEntity.ok(result);

		} catch (Exception e) {
			log.error("Erro ao deletar entidade: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.BAD_REQUEST)
					.body(Map.of("status", "ERROR", "message", e.getMessage()));
		}
	}

	// ==================== PREVIEW ENDPOINTS ====================

	/**
	 * Preview da operação CREATE (DRY-RUN - não executa, apenas mostra o que seria enviado).
	 *
	 * @param entityName Nome da entidade (ex: "cliente", "prestador")
	 * @param request DTO com dados da operação
	 * @return Detalhes completos do que seria enviado ao persistence-crs
	 */
	@PostMapping(value = "/{entityName}/create/preview", consumes = "application/json", produces = "application/json")
	public ResponseEntity<Map<String, Object>> previewCreate(
			@PathVariable String entityName,
			@RequestBody EntityOperationRequest request) {

		log.info("POST /entities/{}/create/preview: virtualId={}, mode={}", entityName, request.getVirtualId(),
				request.getMode());

		try {
			// Validar request
			validateRequest(request);

			// Validar schema carregado
			if (!schemaService.isLoaded()) {
				throw new IllegalStateException(
						"Schema de entidades não carregado. Use POST /specs/load-entities primeiro.");
			}

			// Obter EntityDefinition
			EntityDefinition entityDef = schemaService.getEntityDefinition(entityName);
			if (entityDef == null) {
				throw new IllegalStateException("Entidade não encontrada: " + entityName);
			}

			// Construir contexto de geração
			GenerationContext context = GenerationContext.builder()
					.virtualId(request.getVirtualId())
					.tenantId(request.getTenantId())
					.deterministicMode(true)
					.strictMode(true)
					.build();

			// Gerar dados da entidade (sem executar)
			Map<String, Object> entityData = dataGenerator.generateEntityData(entityDef, context);

			// Construir payload JSON
			String payloadJson = payloadBuilder.buildCreatePayload(entityName, entityData);

			// Obter token
			String token = getAuthToken();

			// Construir URL completa
			String uri = "/e";
			String fullUrl = properties.getPersistenceCrs().getBaseUrl() + uri;

			// Montar resposta de preview
			Map<String, Object> preview = new HashMap<>();
			preview.put("dryRun", true);
			preview.put("message", "Preview da operação CREATE (NÃO foi executada)");

			// HTTP Request Details
			Map<String, Object> httpRequest = new HashMap<>();
			httpRequest.put("method", "POST");
			httpRequest.put("url", fullUrl);

			Map<String, String> headers = new HashMap<>();
			headers.put("Authorization", "Bearer " + maskToken(token));
			headers.put("X-Tenant-Id", request.getTenantId());
			headers.put("Content-Type", "application/json");
			httpRequest.put("headers", headers);

			// Parse payloadJson para Map
			try {
				ObjectMapper mapper = new ObjectMapper();
				@SuppressWarnings("unchecked")
				Map<String, Object> payloadMap = mapper.readValue(payloadJson, Map.class);
				httpRequest.put("body", payloadMap);
			} catch (Exception e) {
				httpRequest.put("body", "Erro ao parsear payload: " + e.getMessage());
			}

			preview.put("httpRequest", httpRequest);

			// Entity Context
			Map<String, Object> entityContext = new HashMap<>();
			entityContext.put("operation", "CREATE");
			entityContext.put("entityName", entityName);
			entityContext.put("virtualId", request.getVirtualId());
			entityContext.put("tenantId", request.getTenantId());
			entityContext.put("mode", request.getMode());
			entityContext.put("attributeCount", entityData.size());
			preview.put("entityContext", entityContext);

			// Auth Info
			Map<String, Object> authInfo = new HashMap<>();
			authInfo.put("authenticated", authService.isAuthenticated());
			authInfo.put("username", authService.getCurrentUsername());
			authInfo.put("tokenSource", authService.isAuthenticated() ? "AuthService (login)" : "application.yml");
			preview.put("authInfo", authInfo);

			log.info("Preview gerado para CREATE de entidade '{}'", entityName);
			return ResponseEntity.ok(preview);

		} catch (IllegalStateException e) {
			log.error("Erro ao gerar preview de CREATE para '{}': {}", entityName, e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("operation", "CREATE");
			errorResponse.put("entityName", entityName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao gerar preview de CREATE para '{}': {}", entityName, e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("operation", "CREATE");
			errorResponse.put("entityName", entityName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Preview da operação UPDATE (DRY-RUN - não executa, apenas mostra o que seria enviado).
	 *
	 * @param entityName Nome da entidade (ex: "cliente", "prestador")
	 * @param request DTO com dados da operação
	 * @return Detalhes completos do que seria enviado ao persistence-crs
	 */
	@PostMapping(value = "/{entityName}/update/preview", consumes = "application/json", produces = "application/json")
	public ResponseEntity<Map<String, Object>> previewUpdate(
			@PathVariable String entityName,
			@RequestBody EntityUpdateRequest request) {

		log.info("POST /entities/{}/update/preview: virtualId={}", entityName, request.getVirtualId());

		try {
			// Validar request
			validateRequest(request);

			// Validar schema carregado
			if (!schemaService.isLoaded()) {
				throw new IllegalStateException(
						"Schema de entidades não carregado. Use POST /specs/load-entities primeiro.");
			}

			// Obter EntityDefinition
			EntityDefinition entityDef = schemaService.getEntityDefinition(entityName);
			if (entityDef == null) {
				throw new IllegalStateException("Entidade não encontrada: " + entityName);
			}

			// Verificar se virtualId existe
			if (!virtualEntityRepo.hasVirtualId(request.getVirtualId())) {
				throw new IllegalStateException(
						"virtualId " + request.getVirtualId() + " não encontrado. Execute CREATE primeiro.");
			}

			// Obter id real
			Long id = virtualEntityRepo.getEntityId(request.getVirtualId());

			// Construir payload JSON
			String payloadJson = payloadBuilder.buildUpdatePayload(entityName, id, request.getData());

			// Obter token
			String token = getAuthToken();

			// Construir URL completa
			String uri = "/e";
			String fullUrl = properties.getPersistenceCrs().getBaseUrl() + uri;

			// Montar resposta de preview
			Map<String, Object> preview = new HashMap<>();
			preview.put("dryRun", true);
			preview.put("message", "Preview da operação UPDATE (NÃO foi executada)");

			// HTTP Request Details
			Map<String, Object> httpRequest = new HashMap<>();
			httpRequest.put("method", "POST");
			httpRequest.put("url", fullUrl);

			Map<String, String> headers = new HashMap<>();
			headers.put("Authorization", "Bearer " + maskToken(token));
			headers.put("X-Tenant-Id", request.getTenantId());
			headers.put("Content-Type", "application/json");
			httpRequest.put("headers", headers);

			// Parse payloadJson para Map
			try {
				ObjectMapper mapper = new ObjectMapper();
				@SuppressWarnings("unchecked")
				Map<String, Object> payloadMap = mapper.readValue(payloadJson, Map.class);
				httpRequest.put("body", payloadMap);
			} catch (Exception e) {
				httpRequest.put("body", "Erro ao parsear payload: " + e.getMessage());
			}

			preview.put("httpRequest", httpRequest);

			// Entity Context
			Map<String, Object> entityContext = new HashMap<>();
			entityContext.put("operation", "UPDATE");
			entityContext.put("entityName", entityName);
			entityContext.put("virtualId", request.getVirtualId());
			entityContext.put("id", id);
			entityContext.put("tenantId", request.getTenantId());
			entityContext.put("fieldsToUpdate", request.getData().size());
			preview.put("entityContext", entityContext);

			// Auth Info
			Map<String, Object> authInfo = new HashMap<>();
			authInfo.put("authenticated", authService.isAuthenticated());
			authInfo.put("username", authService.getCurrentUsername());
			authInfo.put("tokenSource", authService.isAuthenticated() ? "AuthService (login)" : "application.yml");
			preview.put("authInfo", authInfo);

			log.info("Preview gerado para UPDATE de entidade '{}'", entityName);
			return ResponseEntity.ok(preview);

		} catch (IllegalStateException e) {
			log.error("Erro ao gerar preview de UPDATE para '{}': {}", entityName, e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("operation", "UPDATE");
			errorResponse.put("entityName", entityName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao gerar preview de UPDATE para '{}': {}", entityName, e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("operation", "UPDATE");
			errorResponse.put("entityName", entityName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Preview da operação DELETE (DRY-RUN - não executa, apenas mostra o que seria enviado).
	 *
	 * @param entityName Nome da entidade (ex: "cliente", "prestador")
	 * @param request DTO com dados da operação
	 * @return Detalhes completos do que seria enviado ao persistence-crs
	 */
	@PostMapping(value = "/{entityName}/delete/preview", consumes = "application/json", produces = "application/json")
	public ResponseEntity<Map<String, Object>> previewDelete(
			@PathVariable String entityName,
			@RequestBody EntityOperationRequest request) {

		log.info("POST /entities/{}/delete/preview: virtualId={}", entityName, request.getVirtualId());

		try {
			// Validar request
			validateRequest(request);

			// Validar schema carregado
			if (!schemaService.isLoaded()) {
				throw new IllegalStateException(
						"Schema de entidades não carregado. Use POST /specs/load-entities primeiro.");
			}

			// Obter EntityDefinition
			EntityDefinition entityDef = schemaService.getEntityDefinition(entityName);
			if (entityDef == null) {
				throw new IllegalStateException("Entidade não encontrada: " + entityName);
			}

			// Verificar se virtualId existe
			if (!virtualEntityRepo.hasVirtualId(request.getVirtualId())) {
				throw new IllegalStateException(
						"virtualId " + request.getVirtualId() + " não encontrado.");
			}

			// Obter id real
			Long id = virtualEntityRepo.getEntityId(request.getVirtualId());

			// Construir payload JSON
			String payloadJson = payloadBuilder.buildDeletePayload(entityName, id);

			// Obter token
			String token = getAuthToken();

			// Construir URL completa
			String uri = "/e";
			String fullUrl = properties.getPersistenceCrs().getBaseUrl() + uri;

			// Montar resposta de preview
			Map<String, Object> preview = new HashMap<>();
			preview.put("dryRun", true);
			preview.put("message", "Preview da operação DELETE (NÃO foi executada)");

			// HTTP Request Details
			Map<String, Object> httpRequest = new HashMap<>();
			httpRequest.put("method", "POST");
			httpRequest.put("url", fullUrl);

			Map<String, String> headers = new HashMap<>();
			headers.put("Authorization", "Bearer " + maskToken(token));
			headers.put("X-Tenant-Id", request.getTenantId());
			headers.put("Content-Type", "application/json");
			httpRequest.put("headers", headers);

			// Parse payloadJson para Map
			try {
				ObjectMapper mapper = new ObjectMapper();
				@SuppressWarnings("unchecked")
				Map<String, Object> payloadMap = mapper.readValue(payloadJson, Map.class);
				httpRequest.put("body", payloadMap);
			} catch (Exception e) {
				httpRequest.put("body", "Erro ao parsear payload: " + e.getMessage());
			}

			preview.put("httpRequest", httpRequest);

			// Entity Context
			Map<String, Object> entityContext = new HashMap<>();
			entityContext.put("operation", "DELETE");
			entityContext.put("entityName", entityName);
			entityContext.put("virtualId", request.getVirtualId());
			entityContext.put("id", id);
			entityContext.put("tenantId", request.getTenantId());
			preview.put("entityContext", entityContext);

			// Auth Info
			Map<String, Object> authInfo = new HashMap<>();
			authInfo.put("authenticated", authService.isAuthenticated());
			authInfo.put("username", authService.getCurrentUsername());
			authInfo.put("tokenSource", authService.isAuthenticated() ? "AuthService (login)" : "application.yml");
			preview.put("authInfo", authInfo);

			log.info("Preview gerado para DELETE de entidade '{}'", entityName);
			return ResponseEntity.ok(preview);

		} catch (IllegalStateException e) {
			log.error("Erro ao gerar preview de DELETE para '{}': {}", entityName, e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("operation", "DELETE");
			errorResponse.put("entityName", entityName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao gerar preview de DELETE para '{}': {}", entityName, e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("operation", "DELETE");
			errorResponse.put("entityName", entityName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	// ==================== MÉTODOS AUXILIARES ====================

	private void validateRequest(EntityOperationRequest request) {
		if (request.getVirtualId() <= 0) {
			throw new IllegalStateException("virtualId deve ser > 0");
		}
		if (request.getTenantId() == null || request.getTenantId().isBlank()) {
			throw new IllegalStateException("tenantId é obrigatório");
		}
	}

	/**
	 * Obtém token de autenticação (AuthService ou fallback).
	 */
	private String getAuthToken() {
		String tokenFromAuthService = authService.getCurrentToken();
		if (tokenFromAuthService != null && !tokenFromAuthService.isBlank()) {
			return tokenFromAuthService;
		}
		return properties.getAuth().getToken();
	}

	/**
	 * Mascara token para exibição segura (mostra apenas primeiros 20 caracteres).
	 */
	private String maskToken(String token) {
		if (token == null || token.length() <= 20) {
			return token;
		}
		return token.substring(0, 20) + "..." + token.substring(token.length() - 10);
	}

	// ==================== DTOs ====================

	@Data
	public static class SchemaLoadRequest {
		private String schemaKey;
		private String tenantId;
	}

	@Data
	public static class EntityOperationRequest {
		private int virtualId;
		private String tenantId;
		private String mode = "auto";
	}

	@Data
	public static class EntityUpdateRequest extends EntityOperationRequest {
		private Map<String, Object> data;
	}
}
