package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.core.domain.override.CommandAttributeOverride;
import com.yc.robot.core.repository.CommandAttributeOverrideRepository;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para gerenciamento de overrides de atributos em comandos CQRS.
 *
 * Endpoints:
 * - POST /commands/overrides - Registra override para um comando
 * - GET /commands/overrides/{tenantId} - Lista overrides de um tenant
 * - DELETE /commands/overrides - Remove override específico
 *
 * Exemplo de uso:
 *
 * POST /commands/overrides
 * {
 *   "tenantId": "9d77f828-5e8c-4807-b554-5a29e85fc37f",
 *   "orgName": "yc",
 *   "projectName": "ecomigo",
 *   "boundedContext": "assistencia",
 *   "aggregateName": "atendimento",
 *   "commandName": "solicitar",
 *   "overrides": {
 *     "tipodeocorrencia": "Pneu furado",
 *     "cliente": {
 *       "docfiscal": {
 *         "tipo": "CPF",
 *         "doc": "12345678901"
 *       }
 *     }
 *   },
 *   "description": "Customização para testes do comando solicitar"
 * }
 */
@Slf4j
@RestController
@RequestMapping("/commands/overrides")
@RequiredArgsConstructor
public class CommandOverrideController {

	private final CommandAttributeOverrideRepository overrideRepository;

	/**
	 * Registra ou atualiza override de comando.
	 *
	 * @param request DTO com dados do override
	 * @return Mensagem de confirmação
	 */
	@PostMapping
	public ResponseEntity<Map<String, Object>> registerOverride(@RequestBody RegisterCommandOverrideRequest request) {
		log.info("POST /commands/overrides: tenantId={}, command={}.{}.{}",
				request.getTenantId(),
				request.getBoundedContext(),
				request.getAggregateName(),
				request.getCommandName());

		try {
			// Validar request
			validateRequest(request);

			// Criar CommandAttributeOverride
			CommandAttributeOverride override = CommandAttributeOverride.builder()
					.tenantId(request.getTenantId())
					.queryTenantId(request.getQueryTenantId())
					.orgName(request.getOrgName())
					.projectName(request.getProjectName())
					.boundedContext(request.getBoundedContext())
					.aggregateName(request.getAggregateName())
					.commandName(request.getCommandName())
					.overrides(request.getOverrides())
					.description(request.getDescription())
					.build();

			// Registrar override
			overrideRepository.registerOverride(override);

			// Resposta
			Map<String, Object> response = new HashMap<>();
			response.put("status", "SUCCESS");
			response.put("message", "Override registrado com sucesso");
			response.put("key", override.getKey());
			response.put("overrideCount", request.getOverrides().size());
			response.put("description", request.getDescription());

			log.info("Override registrado com sucesso: {}", override.getKey());
			return ResponseEntity.ok(response);

		} catch (IllegalArgumentException e) {
			log.error("Erro de validação ao registrar override: {}", e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao registrar override: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Lista todos os overrides de um tenant.
	 *
	 * @param tenantId Tenant ID
	 * @return Lista de overrides
	 */
	@GetMapping("/{tenantId}")
	public ResponseEntity<Map<String, Object>> listOverrides(@PathVariable String tenantId) {
		log.info("GET /commands/overrides/{}", tenantId);

		try {
			List<CommandAttributeOverride> overrides = overrideRepository.getAllOverridesByTenant(tenantId);

			Map<String, Object> response = new HashMap<>();
			response.put("status", "SUCCESS");
			response.put("tenantId", tenantId);
			response.put("overrideCount", overrides.size());
			response.put("overrides", overrides);

			log.info("Retornando {} overrides para tenant {}", overrides.size(), tenantId);
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao listar overrides do tenant {}: {}", tenantId, e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Remove override específico de comando.
	 *
	 * @param request DTO com identificação do override
	 * @return Mensagem de confirmação
	 */
	@DeleteMapping
	public ResponseEntity<Map<String, Object>> removeOverride(@RequestBody RemoveCommandOverrideRequest request) {
		log.info("DELETE /commands/overrides: tenantId={}, command={}.{}.{}",
				request.getTenantId(),
				request.getBoundedContext(),
				request.getAggregateName(),
				request.getCommandName());

		try {
			boolean removed = overrideRepository.removeOverride(
					request.getTenantId(),
					request.getOrgName(),
					request.getProjectName(),
					request.getBoundedContext(),
					request.getAggregateName(),
					request.getCommandName());

			Map<String, Object> response = new HashMap<>();
			if (removed) {
				response.put("status", "SUCCESS");
				response.put("message", "Override removido com sucesso");
				log.info("Override removido com sucesso");
				return ResponseEntity.ok(response);
			} else {
				response.put("status", "NOT_FOUND");
				response.put("message", "Override não encontrado");
				log.warn("Tentativa de remover override inexistente");
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
			}

		} catch (Exception e) {
			log.error("Erro ao remover override: {}", e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Valida request de registro de override.
	 */
	private void validateRequest(RegisterCommandOverrideRequest request) {
		if (request.getTenantId() == null || request.getTenantId().isBlank()) {
			throw new IllegalArgumentException("tenantId é obrigatório");
		}
		if (request.getOrgName() == null || request.getOrgName().isBlank()) {
			throw new IllegalArgumentException("orgName é obrigatório");
		}
		if (request.getProjectName() == null || request.getProjectName().isBlank()) {
			throw new IllegalArgumentException("projectName é obrigatório");
		}
		if (request.getBoundedContext() == null || request.getBoundedContext().isBlank()) {
			throw new IllegalArgumentException("boundedContext é obrigatório");
		}
		if (request.getAggregateName() == null || request.getAggregateName().isBlank()) {
			throw new IllegalArgumentException("aggregateName é obrigatório");
		}
		if (request.getCommandName() == null || request.getCommandName().isBlank()) {
			throw new IllegalArgumentException("commandName é obrigatório");
		}
		if (request.getOverrides() == null || request.getOverrides().isEmpty()) {
			throw new IllegalArgumentException("overrides não pode ser vazio");
		}
	}

	// ==================== DTOs ====================

	/**
	 * DTO para requisição de registro de override.
	 */
	@Data
	public static class RegisterCommandOverrideRequest {
		private String tenantId;
		private String queryTenantId; // Opcional: tenant para queries no persistence-q
		private String orgName;
		private String projectName;
		private String boundedContext;
		private String aggregateName;
		private String commandName;
		private Map<String, Object> overrides;
		private String description;
	}

	/**
	 * DTO para requisição de remoção de override.
	 */
	@Data
	public static class RemoveCommandOverrideRequest {
		private String tenantId;
		private String orgName;
		private String projectName;
		private String boundedContext;
		private String aggregateName;
		private String commandName;
	}
}
