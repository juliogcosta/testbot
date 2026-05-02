package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.config.ApplicationProperties;
import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.generator.PayloadBuilder;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.service.AuthService;
import com.yc.robot.core.service.CommandExecutor;
import com.yc.robot.core.service.SpecificationService;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para execução de comandos CQRS.
 *
 * Endpoints:
 * - POST /commands/{commandName} - Executa comando (payload automático ou manual)
 *
 * Exemplo de uso:
 *
 * 1. Comando com geração automática:
 * POST /commands/solicitar
 * {
 *   "virtualId": 1,
 *   "tenantId": "3b185104-c2ac-30ac-ba93-3a0678900815",
 *   "mode": "auto"
 * }
 *
 * 2. Comando com referências manuais:
 * POST /commands/ajustar
 * {
 *   "virtualId": 1,
 *   "tenantId": "3b185104-c2ac-30ac-ba93-3a0678900815",
 *   "mode": "auto-with-references",
 *   "references": {
 *     "prestador": {"id": 5},
 *     "servico": {"id": 11}
 *   }
 * }
 *
 * 3. Comando com payload manual completo:
 * POST /commands/solicitar
 * {
 *   "virtualId": 1,
 *   "tenantId": "3b185104-c2ac-30ac-ba93-3a0678900815",
 *   "mode": "manual",
 *   "payload": {
 *     "tipodeocorrencia": "Pneu furado",
 *     "cliente": {"id": 1, "nome": "João Silva", ...},
 *     ...
 *   }
 * }
 */
@Slf4j
@RestController
@RequestMapping("/commands")
@RequiredArgsConstructor
public class CommandController {

	private final CommandExecutor commandExecutor;
	private final SpecificationService specService;
	private final PayloadBuilder payloadBuilder;
	private final AuthService authService;
	private final ApplicationProperties properties;

	/**
	 * Executa comando CQRS.
	 *
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @param request DTO com dados do comando
	 * @return Resultado da execução
	 */
	@PostMapping("/{commandName}")
	public ResponseEntity<Map<String, Object>> executeCommand(
			@PathVariable String commandName,
			@RequestBody CommandRequest request) {

		log.info("POST /commands/{}: virtualId={}, mode={}", commandName, request.getVirtualId(), request.getMode());

		try {
			// Validar request
			validateRequest(request);

			// Construir contexto de geração
			GenerationContext context = buildGenerationContext(request);

			// Executar comando
			Map<String, Object> result;
			if ("manual".equals(request.getMode()) && request.getPayload() != null) {
				// Modo manual: usuário forneceu payload completo
				result = commandExecutor.executeCommandWithManualPayload(
						request.getVirtualId(),
						commandName,
						request.getPayload(),
						context);
			} else {
				// Modo automático (com ou sem referências)
				result = commandExecutor.executeCommand(
						request.getVirtualId(),
						commandName,
						context);
			}

			log.info("Comando '{}' executado com sucesso: aggregateId={}", commandName, result.get("aggregateId"));
			return ResponseEntity.ok(result);

		} catch (IllegalStateException e) {
			log.error("Erro ao executar comando '{}': {}", commandName, e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("commandName", commandName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao executar comando '{}': {}", commandName, e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("commandName", commandName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Preview do comando CQRS (DRY-RUN - não executa, apenas mostra o que seria enviado).
	 *
	 * Reutiliza 100% da lógica de CommandExecutor (validações, consistência eventual, merge de estado).
	 * Diferença: executa com dryRun=true (não envia para persistence-crs).
	 *
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @param request DTO com dados do comando
	 * @return Detalhes completos do que seria enviado ao persistence-crs
	 */
	@PostMapping(value = "/{commandName}/preview", consumes = "application/json", produces = "application/json")
	public ResponseEntity<Map<String, Object>> previewCommand(
			@PathVariable String commandName,
			@RequestBody CommandRequest request) {

		log.info("POST /commands/{}/preview: virtualId={}, mode={}", commandName, request.getVirtualId(),
				request.getMode());

		try {
			// Validar request
			validateRequest(request);

			// Construir contexto de geração
			GenerationContext context = buildGenerationContext(request);

			// Executar em modo DRY-RUN (reutiliza TODA a lógica do CommandExecutor)
			Map<String, Object> result;
			if ("manual".equals(request.getMode()) && request.getPayload() != null) {
				result = commandExecutor.executeCommandWithManualPayload(
						request.getVirtualId(),
						commandName,
						request.getPayload(),
						context,
						true); // ← dryRun = true
			} else {
				result = commandExecutor.executeCommand(
						request.getVirtualId(),
						commandName,
						context,
						true); // ← dryRun = true
			}

			// Adicionar metadados de preview
			result.put("preview", true);
			result.put("message", "Preview do comando (NÃO foi executado)");

			log.info("Preview gerado para comando '{}'", commandName);
			return ResponseEntity.ok(result);

		} catch (IllegalStateException e) {
			log.error("Erro ao gerar preview do comando '{}': {}", commandName, e.getMessage());

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("commandName", commandName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", e.getMessage());

			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);

		} catch (Exception e) {
			log.error("Erro inesperado ao gerar preview do comando '{}': {}", commandName, e.getMessage(), e);

			Map<String, Object> errorResponse = new HashMap<>();
			errorResponse.put("status", "ERROR");
			errorResponse.put("commandName", commandName);
			errorResponse.put("virtualId", request.getVirtualId());
			errorResponse.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
		}
	}

	/**
	 * Valida request.
	 */
	private void validateRequest(CommandRequest request) {
		if (request.getVirtualId() <= 0) {
			throw new IllegalStateException("virtualId deve ser > 0");
		}

		if (request.getTenantId() == null || request.getTenantId().isBlank()) {
			throw new IllegalStateException("tenantId é obrigatório");
		}

		String mode = request.getMode();
		if (mode == null || mode.isBlank()) {
			request.setMode("auto"); // default
		} else if (!mode.equals("auto") && !mode.equals("auto-with-references") && !mode.equals("manual")) {
			throw new IllegalStateException(
					"mode inválido: '" + mode + "'. Valores aceitos: auto, auto-with-references, manual");
		}

		// Se modo manual, payload é obrigatório
		if ("manual".equals(request.getMode()) && request.getPayload() == null) {
			throw new IllegalStateException("mode='manual' requer campo 'payload'");
		}
	}

	/**
	 * Constrói GenerationContext a partir do request.
	 */
	private GenerationContext buildGenerationContext(CommandRequest request) {
		GenerationContext.GenerationContextBuilder builder = GenerationContext.builder()
				.virtualId(request.getVirtualId())
				.tenantId(request.getTenantId())
				.deterministicMode(request.isDeterministicMode())
				.strictMode(true);

		// Seed (se fornecido, senão usa timestamp)
		if (request.getSeed() != null) {
			builder.seed(request.getSeed());
		}

		// Referências a entidades (se fornecidas)
		if (request.getReferences() != null && !request.getReferences().isEmpty()) {
			builder.references(request.getReferences());
		}

		// Obter informações do agregado atual via SpecificationService
		if (specService.isLoaded()) {
			AggregateSpecification aggSpec = specService.getCurrentSpec();
			if (aggSpec != null) {
				builder.orgName(aggSpec.getOrgName())
						.projectName(aggSpec.getProjectName())
						.boundedContext(aggSpec.getBoundedContextName())
						.aggregateName(aggSpec.getAggregateType())
						.aggregateFullyQualifiedName(
								aggSpec.getBoundedContextName() + "." + aggSpec.getAggregateType());
			}
		}

		return builder.build();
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

	/**
	 * DTO para requisição de execução de comando.
	 */
	@Data
	public static class CommandRequest {
		/**
		 * ID virtual do agregado (1, 2, 3...).
		 */
		private int virtualId;

		/**
		 * Tenant ID (obrigatório).
		 */
		private String tenantId;

		/**
		 * Modo de execução:
		 * - "auto": geração automática completa
		 * - "auto-with-references": geração automática + referências manuais
		 * - "manual": payload completo fornecido pelo usuário
		 */
		private String mode = "auto";

		/**
		 * Seed para geração determinística (opcional).
		 */
		private Long seed;

		/**
		 * Modo determinístico (default: true).
		 */
		private boolean deterministicMode = true;

		/**
		 * Referências a entidades (opcional, usado com mode="auto-with-references").
		 * Formato: {"cliente": {"id": 1}, "prestador": {"id": 5}}
		 */
		private Map<String, Map<String, Object>> references;

		/**
		 * Payload manual completo (obrigatório se mode="manual").
		 */
		private Map<String, Object> payload;
	}
}
