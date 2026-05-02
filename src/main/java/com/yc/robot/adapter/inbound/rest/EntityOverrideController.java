package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.yc.robot.core.domain.override.EntityAttributeOverride;
import com.yc.robot.core.repository.EntityAttributeOverrideRepository;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para gerenciar ajustes/overrides de atributos de entidades.
 *
 * Endpoints:
 * - POST /entities/overrides - Registrar ajustes de atributos
 * - GET /entities/overrides - Consultar ajustes registrados
 * - DELETE /entities/overrides - Remover ajustes
 * - GET /entities/overrides/stats - Estatísticas de ajustes
 *
 * Exemplo de uso:
 *
 * 1. Registrar ajuste para whatsapp de cliente:
 * POST /entities/overrides
 * {
 *   "tenantId": "3b185104-c2ac-30ac-ba93-3a0678900815",
 *   "entityName": "cliente",
 *   "overrides": {
 *     "whatsapp": {"ddd": "11", "numero": "999999999", "tipo": "CELULAR"},
 *     "endereco": {"logradouro": "Av. Paulista", "numero": "1000", "cidade": "São Paulo"}
 *   }
 * }
 *
 * 2. Consultar ajustes de uma entidade:
 * GET /entities/overrides?tenantId=3b18...815&entityName=cliente
 *
 * 3. Remover ajuste específico:
 * DELETE /entities/overrides?tenantId=3b18...815&entityName=cliente&attributePath=whatsapp
 */
@Slf4j
@RestController
@RequestMapping("/entities/overrides")
@RequiredArgsConstructor
public class EntityOverrideController {

	private final EntityAttributeOverrideRepository overrideRepo;

	/**
	 * Registra ajustes de atributos para uma entidade.
	 *
	 * POST /entities/overrides
	 * Body: {
	 *   "tenantId": "...",
	 *   "entityName": "cliente",
	 *   "overrides": {
	 *     "whatsapp": {"ddd": "11", "numero": "999999999"},
	 *     "endereco": {"logradouro": "Av. Paulista", "numero": "1000"}
	 *   }
	 * }
	 *
	 * @param request DTO com tenant, entidade e overrides
	 * @return Confirmação de registro
	 */
	@PostMapping
	public ResponseEntity<Map<String, Object>> registerOverrides(@RequestBody RegisterOverridesRequest request) {
		log.info("POST /entities/overrides: tenantId={}, entityName={}, overrides={}",
				request.getTenantId(), request.getEntityName(), request.getOverrides().size());

		try {
			// Validar request
			if (request.getTenantId() == null || request.getTenantId().isBlank()) {
				throw new IllegalStateException("tenantId é obrigatório");
			}
			if (request.getEntityName() == null || request.getEntityName().isBlank()) {
				throw new IllegalStateException("entityName é obrigatório");
			}
			if (request.getOverrides() == null || request.getOverrides().isEmpty()) {
				throw new IllegalStateException("overrides não pode ser vazio");
			}

			// Converter Map de overrides para lista de EntityAttributeOverride
			List<EntityAttributeOverride> overrideList = request.getOverrides().entrySet().stream()
					.map(entry -> EntityAttributeOverride.builder()
							.tenantId(request.getTenantId())
							.entityName(request.getEntityName())
							.attributePath(entry.getKey())
							.overrideValue(entry.getValue())
							.description(request.getDescription())
							.build())
					.collect(Collectors.toList());

			// Registrar todos os overrides
			overrideRepo.registerAll(overrideList);

			// Montar resposta
			Map<String, Object> response = new HashMap<>();
			response.put("status", "REGISTERED");
			response.put("message", "Ajustes registrados com sucesso");
			response.put("tenantId", request.getTenantId());
			response.put("entityName", request.getEntityName());
			response.put("overrideCount", overrideList.size());
			response.put("registeredAttributes", request.getOverrides().keySet());

			log.info("Ajustes registrados: {} overrides para {}:{}", overrideList.size(),
					request.getTenantId(), request.getEntityName());

			return ResponseEntity.ok(response);

		} catch (IllegalStateException e) {
			log.error("Erro ao registrar ajustes: {}", e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao registrar ajustes: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Consulta ajustes registrados.
	 *
	 * GET /entities/overrides
	 * Query params:
	 * - tenantId (obrigatório)
	 * - entityName (opcional - se omitido, retorna todos do tenant)
	 * - attributePath (opcional - se informado, retorna apenas esse atributo)
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade (opcional)
	 * @param attributePath Caminho do atributo (opcional)
	 * @return Lista de ajustes
	 */
	@GetMapping
	public ResponseEntity<Map<String, Object>> getOverrides(
			@RequestParam String tenantId,
			@RequestParam(required = false) String entityName,
			@RequestParam(required = false) String attributePath) {

		log.info("GET /entities/overrides: tenantId={}, entityName={}, attributePath={}",
				tenantId, entityName, attributePath);

		try {
			List<EntityAttributeOverride> overrides;

			// Caso 1: attributePath específico
			if (attributePath != null && !attributePath.isBlank()) {
				if (entityName == null || entityName.isBlank()) {
					throw new IllegalStateException("entityName é obrigatório quando attributePath é informado");
				}
				EntityAttributeOverride override = overrideRepo.getOverride(tenantId, entityName, attributePath);
				overrides = override != null ? List.of(override) : List.of();

				// Caso 2: todos de uma entidade
			} else if (entityName != null && !entityName.isBlank()) {
				overrides = overrideRepo.getOverridesByEntity(tenantId, entityName);

				// Caso 3: todos de um tenant
			} else {
				overrides = overrideRepo.getOverridesByTenant(tenantId);
			}

			// Montar resposta
			Map<String, Object> response = new HashMap<>();
			response.put("tenantId", tenantId);
			response.put("entityName", entityName);
			response.put("attributePath", attributePath);
			response.put("overrideCount", overrides.size());

			// Agrupar por entidade para melhor visualização
			Map<String, Map<String, Object>> overridesByEntity = new HashMap<>();
			for (EntityAttributeOverride override : overrides) {
				String entity = override.getEntityName();
				overridesByEntity.putIfAbsent(entity, new HashMap<>());
				overridesByEntity.get(entity).put(override.getAttributePath(), override.getOverrideValue());
			}

			response.put("overrides", overridesByEntity);

			return ResponseEntity.ok(response);

		} catch (IllegalStateException e) {
			log.error("Erro ao consultar ajustes: {}", e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao consultar ajustes: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Remove ajustes registrados.
	 *
	 * DELETE /entities/overrides
	 * Query params:
	 * - tenantId (obrigatório)
	 * - entityName (opcional - se omitido, remove todos do tenant)
	 * - attributePath (opcional - se informado, remove apenas esse atributo)
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade (opcional)
	 * @param attributePath Caminho do atributo (opcional)
	 * @return Confirmação de remoção
	 */
	@DeleteMapping
	public ResponseEntity<Map<String, Object>> removeOverrides(
			@RequestParam String tenantId,
			@RequestParam(required = false) String entityName,
			@RequestParam(required = false) String attributePath) {

		log.info("DELETE /entities/overrides: tenantId={}, entityName={}, attributePath={}",
				tenantId, entityName, attributePath);

		try {
			int removedCount;

			// Caso 1: attributePath específico
			if (attributePath != null && !attributePath.isBlank()) {
				if (entityName == null || entityName.isBlank()) {
					throw new IllegalStateException("entityName é obrigatório quando attributePath é informado");
				}
				boolean removed = overrideRepo.removeOverride(tenantId, entityName, attributePath);
				removedCount = removed ? 1 : 0;

				// Caso 2: todos de uma entidade
			} else if (entityName != null && !entityName.isBlank()) {
				removedCount = overrideRepo.removeOverridesByEntity(tenantId, entityName);

				// Caso 3: todos de um tenant
			} else {
				removedCount = overrideRepo.removeOverridesByTenant(tenantId);
			}

			// Montar resposta
			Map<String, Object> response = new HashMap<>();
			response.put("status", "REMOVED");
			response.put("message", "Ajustes removidos com sucesso");
			response.put("tenantId", tenantId);
			response.put("entityName", entityName);
			response.put("attributePath", attributePath);
			response.put("removedCount", removedCount);

			log.info("Ajustes removidos: {} overrides", removedCount);

			return ResponseEntity.ok(response);

		} catch (IllegalStateException e) {
			log.error("Erro ao remover ajustes: {}", e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao remover ajustes: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Retorna estatísticas sobre ajustes registrados.
	 *
	 * GET /entities/overrides/stats
	 *
	 * @return Estatísticas
	 */
	@GetMapping("/stats")
	public ResponseEntity<Map<String, Object>> getStats() {
		log.debug("GET /entities/overrides/stats");

		Map<String, Object> stats = overrideRepo.getStats();
		return ResponseEntity.ok(stats);
	}

	// ==================== DTOs ====================

	/**
	 * DTO para requisição de registro de ajustes.
	 */
	@Data
	public static class RegisterOverridesRequest {
		/**
		 * Tenant ID.
		 */
		private String tenantId;

		/**
		 * Nome da entidade (ex: "cliente", "prestador").
		 */
		private String entityName;

		/**
		 * Map de ajustes: attributePath → overrideValue.
		 * Exemplo:
		 * {
		 *   "whatsapp": {"ddd": "11", "numero": "999999999"},
		 *   "endereco": {"logradouro": "Av. Paulista", "numero": "1000"}
		 * }
		 */
		private Map<String, Object> overrides;

		/**
		 * Descrição/comentário (opcional).
		 */
		private String description;
	}
}
