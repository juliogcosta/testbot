package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.config.PollingProperties;
import com.yc.robot.config.PollingProperties.CommandPollingConfig;
import com.yc.robot.config.RedisKeyBuilder;
import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.spec.EntitySpec;
import com.yc.robot.core.repository.VirtualAggregateRepository;
import com.yc.robot.core.service.EntitySchemaService;
import com.yc.robot.core.service.SpecificationService;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para descoberta de especificações CQRS/BPMN e schemas de entidades.
 *
 * Endpoints CQRS (Agregados):
 * - POST /specs/load - Carrega especificações CQRS do Redis
 * - GET /specs/info - Informações sobre specs carregadas
 * - GET /specs/bounded-contexts - Lista bounded contexts
 * - GET /specs/aggregates - Lista agregados por bounded context
 * - GET /specs/commands - Lista comandos por agregado
 * - GET /specs/commands/{commandName} - Detalhes de um comando
 * - GET /specs/states - Todos os estados possíveis do agregado
 *
 * Endpoints Entidades (Convencionais):
 * - POST /specs/load-entities - Carrega schema de entidades do Redis
 * - GET /specs/entities/info - Informações sobre schema de entidades
 *
 * Endpoints Virtual Aggregates:
 * - GET /specs/virtual-aggregates - Lista todos os mapeamentos virtualId → aggregateId
 * - GET /specs/virtual-aggregates/{virtualId} - Consulta aggregateId de um virtualId específico
 *
 * Endpoints Polling Configuration:
 * - GET /specs/polling/config - Retorna configuração de polling (padrão e por comando)
 * - GET /specs/polling/config/{commandName} - Retorna configuração de polling de um comando específico
 */
@Slf4j
@RestController
@RequestMapping("/specs")
@RequiredArgsConstructor
public class DiscoveryController {

	private final SpecificationService specService;
	private final EntitySchemaService entitySchemaService;
	private final RedisKeyBuilder redisKeyBuilder;
	private final VirtualAggregateRepository virtualAggregateRepo;
	private final PollingProperties pollingProperties;

	/**
	 * Carrega especificações do Redis.
	 *
	 * POST /specs/load
	 * Body: {
	 *   "writeModelKey": "9d77f828-5e8c-4807-b554-5a29e85fc37f",
	 *   "readModelKey": "9d77f828-5e8c-4807-b554-5a29e85fc37f"
	 * }
	 *
	 * IMPORTANTE: writeModelKey e readModelKey são tenant IDs (UUIDs).
	 * O sistema constrói automaticamente as chaves Redis completas:
	 * - Write: ENGINE:persistence:cqrs:SETUP-TO:{writeModelKey}:wm
	 * - Read: ENGINE:persistence:SETUP-TO:{readModelKey}
	 *
	 * @param request DTO com tenant IDs
	 * @return Info sobre bounded contexts, agregados, comandos disponíveis
	 */
	@PostMapping("/load")
	public ResponseEntity<Map<String, Object>> loadSpecifications(@RequestBody LoadSpecsRequest request) {
		log.info("POST /specs/load: writeModelKey={}, readModelKey={}",
				request.getWriteModelKey(), request.getReadModelKey());

		try {
			// Construir chaves Redis completas a partir dos tenant IDs
			String fullWriteModelKey = redisKeyBuilder.buildWriteModelKey(request.getWriteModelKey());
			String fullReadModelKey = redisKeyBuilder.buildReadModelKey(request.getReadModelKey());

			log.debug("Chaves Redis construídas: write={}, read={}", fullWriteModelKey, fullReadModelKey);

			// Carregar especificações CQRS via SpecificationService
			specService.loadSpecifications(fullWriteModelKey, fullReadModelKey);

			// Retornar info sobre specs carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("status", "LOADED");
			response.put("message", "Especificações CQRS carregadas e validadas com sucesso");
			response.put("boundedContexts", specService.getBoundedContexts());
			response.put("aggregates", specService.getAggregates());
			response.put("commands", specService.getCommandsByAggregate());
			response.put("states", specService.getAllStates());

			log.info("Especificações carregadas com sucesso");
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao carregar especificações: {}", e.getMessage(), e);

			Map<String, Object> response = new HashMap<>();
			response.put("status", "ERROR");
			response.put("message", "Falha ao carregar especificações: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna informações sobre especificações carregadas.
	 *
	 * GET /specs/info
	 *
	 * @return Informações detalhadas (org, project, boundedContext, aggregate, comandos, eventos)
	 */
	@GetMapping("/info")
	public ResponseEntity<Map<String, Object>> getSpecificationInfo() {
		log.debug("GET /specs/info");

		if (!specService.isLoaded()) {
			Map<String, Object> response = new HashMap<>();
			response.put("loaded", false);
			response.put("message", "Nenhuma especificação carregada. Use POST /specs/load");
			return ResponseEntity.ok(response);
		}

		try {
			Map<String, Object> response = specService.getLoadInfo();
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar info de specs: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna lista de bounded contexts disponíveis.
	 *
	 * GET /specs/bounded-contexts
	 *
	 * @return Lista de bounded contexts
	 */
	@GetMapping("/bounded-contexts")
	public ResponseEntity<?> getBoundedContexts() {
		log.debug("GET /specs/bounded-contexts");

		try {
			List<String> boundedContexts = specService.getBoundedContexts();
			return ResponseEntity.ok(boundedContexts);

		} catch (IllegalStateException e) {
			// Specs não carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(response);

		} catch (Exception e) {
			log.error("Erro ao consultar bounded contexts: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna mapa de agregados por bounded context.
	 *
	 * GET /specs/aggregates
	 *
	 * @return Map: boundedContext → List<aggregateType>
	 */
	@GetMapping("/aggregates")
	public ResponseEntity<?> getAggregates() {
		log.debug("GET /specs/aggregates");

		try {
			Map<String, List<String>> aggregates = specService.getAggregates();
			return ResponseEntity.ok(aggregates);

		} catch (IllegalStateException e) {
			// Specs não carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(response);

		} catch (Exception e) {
			log.error("Erro ao consultar agregados: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna mapa de comandos agrupados por agregado.
	 *
	 * GET /specs/commands
	 *
	 * @return Map: "boundedContext.aggregate" → List<commandName>
	 */
	@GetMapping("/commands")
	public ResponseEntity<?> getCommands() {
		log.debug("GET /specs/commands");

		try {
			Map<String, List<String>> commands = specService.getCommandsByAggregate();
			return ResponseEntity.ok(commands);

		} catch (IllegalStateException e) {
			// Specs não carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(response);

		} catch (Exception e) {
			log.error("Erro ao consultar comandos: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna detalhes de um comando específico.
	 *
	 * GET /specs/commands/{commandName}
	 *
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @return CommandSpec com detalhes completos do comando
	 */
	@GetMapping("/commands/{commandName}")
	public ResponseEntity<?> getCommandDetails(@PathVariable String commandName) {
		log.debug("GET /specs/commands/{}", commandName);

		try {
			CommandSpec cmdSpec = specService.getCommandSpec(commandName);

			if (cmdSpec == null) {
				Map<String, Object> response = new HashMap<>();
				response.put("error", "Comando não encontrado: " + commandName);
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
			}

			// Converter CommandSpec para Map para serialização JSON
			Map<String, Object> response = new HashMap<>();
			response.put("name", cmdSpec.getName());
			response.put("endState", cmdSpec.getEndState());
			response.put("fromState", cmdSpec.getFromState());
			response.put("roles", cmdSpec.getRoles());
			response.put("attributes", cmdSpec.getAttributes());
			response.put("singleValueObjects", cmdSpec.getSingleValueObjects());
			response.put("multipleValueObjects", cmdSpec.getMultipleValueObjects());
			response.put("hasValueObjects", cmdSpec.hasValueObjects());
			response.put("allAttributes", cmdSpec.getAllAttributes());

			return ResponseEntity.ok(response);

		} catch (IllegalStateException e) {
			// Specs não carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(response);

		} catch (Exception e) {
			log.error("Erro ao consultar comando {}: {}", commandName, e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna todos os estados possíveis do agregado.
	 *
	 * GET /specs/states
	 *
	 * @return Lista de estados (ex: ["SOLICITADO", "AJUSTADO", "CONFIRMADO"])
	 */
	@GetMapping("/states")
	public ResponseEntity<?> getStates() {
		log.debug("GET /specs/states");

		try {
			List<String> states = specService.getAllStates();
			return ResponseEntity.ok(states);

		} catch (IllegalStateException e) {
			// Specs não carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(response);

		} catch (Exception e) {
			log.error("Erro ao consultar estados: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna detalhes da entidade do read model (projeção).
	 *
	 * GET /specs/entity
	 *
	 * @return EntitySpec com estrutura da tabela de projeção
	 */
	@GetMapping("/entity")
	public ResponseEntity<?> getReadModelEntity() {
		log.debug("GET /specs/entity");

		try {
			EntitySpec entitySpec = specService.getReadModelEntity();

			// Converter EntitySpec para Map para serialização JSON
			Map<String, Object> response = new HashMap<>();
			response.put("name", entitySpec.getName());
			response.put("dbType", entitySpec.getDbType());
			response.put("comment", entitySpec.getComment());
			response.put("readRoles", entitySpec.getReadRoles());
			response.put("writeRoles", entitySpec.getWriteRoles());
			response.put("attributes", entitySpec.getAttributes());
			response.put("uniqueKeys", entitySpec.getUniqueKeys());
			response.put("timestampAttributes", entitySpec.getTimestampAttributes());
			response.put("jsonAttributes", entitySpec.getJsonAttributes());

			return ResponseEntity.ok(response);

		} catch (IllegalStateException e) {
			// Specs não carregadas
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(response);

		} catch (Exception e) {
			log.error("Erro ao consultar entidade do read model: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Limpa especificações carregadas da memória.
	 *
	 * POST /specs/clear
	 *
	 * @return Mensagem de confirmação
	 */
	@PostMapping("/clear")
	public ResponseEntity<Map<String, Object>> clearSpecifications() {
		log.info("POST /specs/clear");

		try {
			specService.clear();

			Map<String, Object> response = new HashMap<>();
			response.put("status", "CLEARED");
			response.put("message", "Especificações removidas da memória");

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao limpar especificações: {}", e.getMessage(), e);

			Map<String, Object> response = new HashMap<>();
			response.put("status", "ERROR");
			response.put("message", "Falha ao limpar especificações: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Carrega schema de entidades convencionais do Redis.
	 *
	 * POST /specs/load-entities
	 * Body: {"tenantId": "9d77f828-5e8c-4807-b554-5a29e85fc37f"}
	 *
	 * IMPORTANTE: tenantId é um UUID.
	 * O sistema constrói automaticamente a chave Redis completa:
	 * - Entity Schema: ENGINE:persistence:SETUP-TO:{tenantId}
	 *
	 * @param request DTO com tenant ID
	 * @return Info sobre entidades carregadas
	 */
	@PostMapping("/load-entities")
	public ResponseEntity<Map<String, Object>> loadEntitySchema(@RequestBody LoadEntitySchemaRequest request) {
		log.info("POST /specs/load-entities: tenantId={}", request.getTenantId());

		try {
			// Construir chave Redis completa a partir do tenant ID
			String entitySchemaKey = redisKeyBuilder.buildEntitySchemaKey(request.getTenantId());

			log.debug("Chave Redis construída: entitySchemaKey={}", entitySchemaKey);

			// Carregar schema de entidades via EntitySchemaService
			entitySchemaService.loadSchema(entitySchemaKey, request.getTenantId());

			// Retornar info sobre schema carregado
			Map<String, Object> response = new HashMap<>();
			response.put("status", "LOADED");
			response.put("message", "Schema de entidades carregado e validado com sucesso");
			response.put("schemaName", entitySchemaService.getCurrentSchema().getSchemaName());
			response.put("tenantId", request.getTenantId());
			response.put("entityCount", entitySchemaService.getEntityNames().size());
			response.put("entities", entitySchemaService.getEntityNames());

			log.info("Schema de entidades carregado com sucesso");
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao carregar schema de entidades: {}", e.getMessage(), e);

			Map<String, Object> response = new HashMap<>();
			response.put("status", "ERROR");
			response.put("message", "Falha ao carregar schema de entidades: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna informações sobre schema de entidades carregado.
	 *
	 * GET /specs/entities/info
	 *
	 * @return Informações detalhadas (schemaName, tenantId, entidades, atributos)
	 */
	@GetMapping("/entities/info")
	public ResponseEntity<Map<String, Object>> getEntitySchemaInfo() {
		log.debug("GET /specs/entities/info");

		if (!entitySchemaService.isLoaded()) {
			Map<String, Object> response = new HashMap<>();
			response.put("loaded", false);
			response.put("message", "Nenhum schema de entidades carregado. Use POST /specs/load-entities");
			return ResponseEntity.ok(response);
		}

		try {
			Map<String, Object> response = entitySchemaService.getLoadInfo();
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar info de schema de entidades: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna todos os mapeamentos de virtual IDs para aggregate IDs.
	 *
	 * GET /virtual-aggregates
	 *
	 * @return Map com todos os mapeamentos (virtualId → aggregateId)
	 */
	@GetMapping("/virtual-aggregates")
	public ResponseEntity<Map<String, Object>> getAllVirtualAggregates() {
		log.debug("GET /virtual-aggregates");

		try {
			Map<Integer, String> mappings = virtualAggregateRepo.getAllMappings();

			Map<String, Object> response = new HashMap<>();
			response.put("specId", virtualAggregateRepo.getSpecId());
			response.put("totalAggregates", mappings.size());
			response.put("mappings", mappings);

			log.debug("Retornando {} mapeamentos de virtual aggregates", mappings.size());
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar virtual aggregates: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna aggregate ID de um virtual ID específico.
	 *
	 * GET /virtual-aggregates/{virtualId}
	 *
	 * @param virtualId ID virtual (1, 2, 3...)
	 * @return aggregateId (UUID) ou erro 404 se não existe
	 */
	@GetMapping("/virtual-aggregates/{virtualId}")
	public ResponseEntity<Map<String, Object>> getVirtualAggregate(@PathVariable int virtualId) {
		log.debug("GET /virtual-aggregates/{}", virtualId);

		try {
			String aggregateId = virtualAggregateRepo.getAggregateId(virtualId);

			Map<String, Object> response = new HashMap<>();
			if (aggregateId != null) {
				response.put("virtualId", virtualId);
				response.put("aggregateId", aggregateId);
				response.put("exists", true);
				return ResponseEntity.ok(response);
			} else {
				response.put("virtualId", virtualId);
				response.put("exists", false);
				response.put("message", "Virtual ID não encontrado");
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
			}

		} catch (Exception e) {
			log.error("Erro ao consultar virtual aggregate {}: {}", virtualId, e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	// ==================== DTOs ====================

	/**
	 * DTO para requisição de carregamento de especificações CQRS.
	 */
	@Data
	public static class LoadSpecsRequest {
		private String writeModelKey;
		private String readModelKey;
	}

	/**
	 * DTO para requisição de carregamento de schema de entidades.
	 */
	@Data
	public static class LoadEntitySchemaRequest {
		private String tenantId;
	}

	/**
	 * Retorna configuração de polling global e por comando.
	 *
	 * GET /specs/polling/config
	 *
	 * @return Configuração de polling (defaults + comandos customizados)
	 */
	@GetMapping("/polling/config")
	public ResponseEntity<Map<String, Object>> getPollingConfig() {
		log.debug("GET /specs/polling/config");

		try {
			Map<String, Object> response = new HashMap<>();

			// Configuração padrão (global)
			Map<String, Object> defaultConfig = new HashMap<>();
			defaultConfig.put("initialDelayMs", pollingProperties.getInitialDelayMs());
			defaultConfig.put("maxDelayMs", pollingProperties.getMaxDelayMs());
			defaultConfig.put("backoffMultiplier", pollingProperties.getBackoffMultiplier());
			defaultConfig.put("maxAttempts", pollingProperties.getMaxAttempts());

			response.put("default", defaultConfig);

			// Configurações específicas por comando
			Map<String, Map<String, Object>> commandsConfig = new HashMap<>();
			if (pollingProperties.getCommands() != null && !pollingProperties.getCommands().isEmpty()) {
				pollingProperties.getCommands().forEach((commandName, config) -> {
					Map<String, Object> commandConfigMap = new HashMap<>();
					commandConfigMap.put("initialDelayMs", config.getInitialDelayMs() != null ? config.getInitialDelayMs() : pollingProperties.getInitialDelayMs());
					commandConfigMap.put("maxDelayMs", config.getMaxDelayMs() != null ? config.getMaxDelayMs() : pollingProperties.getMaxDelayMs());
					commandConfigMap.put("backoffMultiplier", config.getBackoffMultiplier() != null ? config.getBackoffMultiplier() : pollingProperties.getBackoffMultiplier());
					commandConfigMap.put("maxAttempts", config.getMaxAttempts() != null ? config.getMaxAttempts() : pollingProperties.getMaxAttempts());
					commandsConfig.put(commandName, commandConfigMap);
				});
			}

			response.put("commands", commandsConfig);
			response.put("totalCustomCommands", commandsConfig.size());

			log.debug("Retornando configuração de polling: {} comandos customizados", commandsConfig.size());
			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar configuração de polling: {}", e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Retorna configuração de polling de um comando específico (resolvida).
	 *
	 * GET /specs/polling/config/{commandName}
	 *
	 * @param commandName Nome do comando (ex: "solicitar", "finalizar")
	 * @return Configuração resolvida (custom ou default) que será usada para este comando
	 */
	@GetMapping("/polling/config/{commandName}")
	public ResponseEntity<Map<String, Object>> getPollingConfigForCommand(@PathVariable String commandName) {
		log.debug("GET /specs/polling/config/{}", commandName);

		try {
			// Obter configuração resolvida (usa lógica de fallback)
			CommandPollingConfig config = pollingProperties.getConfigForCommand(commandName);

			Map<String, Object> response = new HashMap<>();
			response.put("commandName", commandName);
			response.put("initialDelayMs", config.getInitialDelayMs());
			response.put("maxDelayMs", config.getMaxDelayMs());
			response.put("backoffMultiplier", config.getBackoffMultiplier());
			response.put("maxAttempts", config.getMaxAttempts());

			// Indicar se config é customizada ou padrão
			boolean isCustom = pollingProperties.getCommands() != null && pollingProperties.getCommands().containsKey(commandName);
			response.put("isCustomConfig", isCustom);
			response.put("configSource", isCustom ? "command-specific" : "default");

			// Calcular estimativa de duração máxima (baseado em backoff exponencial)
			long estimatedMaxDuration = calculateMaxPollingDuration(config);
			response.put("estimatedMaxDurationMs", estimatedMaxDuration);

			log.debug("Configuração de polling para comando '{}': custom={}, estimatedMaxDuration={}ms",
					commandName, isCustom, estimatedMaxDuration);

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar configuração de polling para comando {}: {}", commandName, e.getMessage(), e);
			Map<String, Object> response = new HashMap<>();
			response.put("error", e.getMessage());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Calcula duração máxima estimada de polling baseado em backoff exponencial.
	 *
	 * Fórmula: sum(delays) onde delay[i] = min(initialDelay * multiplier^i, maxDelay)
	 *
	 * @param config Configuração de polling
	 * @return Duração máxima estimada em milissegundos
	 */
	private long calculateMaxPollingDuration(CommandPollingConfig config) {
		long totalDuration = 0;
		int currentDelay = config.getInitialDelayMs();

		for (int i = 0; i < config.getMaxAttempts(); i++) {
			totalDuration += currentDelay;
			// Aplicar backoff exponencial com teto em maxDelay
			currentDelay = Math.min((int) (currentDelay * config.getBackoffMultiplier()), config.getMaxDelayMs());
		}

		return totalDuration;
	}
}
