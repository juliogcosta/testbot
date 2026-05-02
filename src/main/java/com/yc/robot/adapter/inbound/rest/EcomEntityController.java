package com.yc.robot.adapter.inbound.rest;

import com.yc.robot.adapter.outbound.ecom.EcomSuporteClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Controller REST para operações CRUD em entidades do microserviço ecom.suporte.
 *
 * Este controller atua como PROXY entre exp-robot e ecom.suporte, permitindo
 * criar, buscar e deletar instâncias das entidades:
 * - clientes
 * - prestadores
 * - servicos
 * - servicodeprestador
 * - veiculos
 *
 * Todos os endpoints requerem:
 * - Authorization: Bearer {token}
 * - X-Tenant-Id: {tenantId}
 *
 * Endpoints:
 * - GET /ecom-entities/{entityType} - Buscar todas as entidades
 * - GET /ecom-entities/{entityType}/{id} - Buscar entidade por ID
 * - POST /ecom-entities/{entityType} - Criar nova entidade
 * - DELETE /ecom-entities/{entityType}/{id} - Deletar entidade
 */
@Slf4j
@RestController
@RequestMapping("/ecom-entities")
@RequiredArgsConstructor
public class EcomEntityController {

	private final EcomSuporteClient ecomSuporteClient;

	// Tipos de entidades suportados
	private static final Set<String> SUPPORTED_ENTITY_TYPES = Set.of(
			"clientes",
			"prestadores",
			"servicos",
			"servicodeprestador",
			"veiculos"
	);

	/**
	 * Busca todas as entidades de um tipo específico.
	 *
	 * @param entityType Tipo da entidade (clientes, prestadores, servicos, servicodeprestador, veiculos)
	 * @param authorization Header Authorization (Bearer token)
	 * @param tenantId Header X-Tenant-Id
	 * @return Lista de entidades
	 *
	 * Exemplo:
	 * GET /ecom-entities/clientes
	 * Headers:
	 *   Authorization: Bearer eyJhbGc...
	 *   X-Tenant-Id: 9d77f828-5e8c-4807-b554-5a29e85fc37f
	 */
	@GetMapping("/{entityType}")
	public ResponseEntity<Map<String, Object>> findAll(
			@PathVariable String entityType,
			@RequestHeader("Authorization") String authorization,
			@RequestHeader("X-Tenant-Id") String tenantId) {

		log.info("GET /ecom-entities/{}: tenantId={}", entityType, tenantId);

		try {
			// Validar tipo de entidade
			if (!SUPPORTED_ENTITY_TYPES.contains(entityType)) {
				return ResponseEntity.status(HttpStatus.BAD_REQUEST)
						.body(Map.of(
								"error", "Tipo de entidade não suportado: " + entityType,
								"supportedTypes", SUPPORTED_ENTITY_TYPES
						));
			}

			// Fazer requisição ao ecom.suporte
			List<Map<String, Object>> entities = ecomSuporteClient.findAll(entityType, authorization, tenantId);

			log.info("findAll successful: entityType={}, count={}", entityType, entities.size());

			return ResponseEntity.ok(Map.of(
					"entityType", entityType,
					"count", entities.size(),
					"data", entities
			));

		} catch (Exception e) {
			log.error("Error in findAll: entityType={}", entityType, e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body(Map.of(
							"error", "Erro ao buscar entidades: " + e.getMessage(),
							"entityType", entityType
					));
		}
	}

	/**
	 * Busca uma entidade por ID.
	 *
	 * @param entityType Tipo da entidade
	 * @param id ID da entidade
	 * @param authorization Header Authorization
	 * @param tenantId Header X-Tenant-Id
	 * @return Entidade encontrada
	 *
	 * Exemplo:
	 * GET /ecom-entities/clientes/123e4567-e89b-12d3-a456-426614174000
	 * Headers:
	 *   Authorization: Bearer eyJhbGc...
	 *   X-Tenant-Id: 9d77f828-5e8c-4807-b554-5a29e85fc37f
	 */
	@GetMapping("/{entityType}/{id}")
	public ResponseEntity<Map<String, Object>> findById(
			@PathVariable String entityType,
			@PathVariable String id,
			@RequestHeader("Authorization") String authorization,
			@RequestHeader("X-Tenant-Id") String tenantId) {

		log.info("GET /ecom-entities/{}/{}: tenantId={}", entityType, id, tenantId);

		try {
			// Validar tipo de entidade
			if (!SUPPORTED_ENTITY_TYPES.contains(entityType)) {
				return ResponseEntity.status(HttpStatus.BAD_REQUEST)
						.body(Map.of(
								"error", "Tipo de entidade não suportado: " + entityType,
								"supportedTypes", SUPPORTED_ENTITY_TYPES
						));
			}

			// Fazer requisição ao ecom.suporte
			Map<String, Object> entity = ecomSuporteClient.findById(entityType, id, authorization, tenantId);

			log.info("findById successful: entityType={}, id={}", entityType, id);

			return ResponseEntity.ok(Map.of(
					"entityType", entityType,
					"id", id,
					"data", entity
			));

		} catch (Exception e) {
			log.error("Error in findById: entityType={}, id={}", entityType, id, e);

			// Diferenciar erro 404 vs erro 500
			if (e.getMessage() != null && e.getMessage().contains("404")) {
				return ResponseEntity.status(HttpStatus.NOT_FOUND)
						.body(Map.of(
								"error", "Entidade não encontrada",
								"entityType", entityType,
								"id", id
						));
			}

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body(Map.of(
							"error", "Erro ao buscar entidade: " + e.getMessage(),
							"entityType", entityType,
							"id", id
					));
		}
	}

	/**
	 * Cria uma nova entidade.
	 *
	 * @param entityType Tipo da entidade
	 * @param entityData Dados da entidade (JSON body)
	 * @param authorization Header Authorization
	 * @param tenantId Header X-Tenant-Id
	 * @return Entidade criada
	 *
	 * Exemplo:
	 * POST /ecom-entities/clientes
	 * Headers:
	 *   Authorization: Bearer eyJhbGc...
	 *   X-Tenant-Id: 9d77f828-5e8c-4807-b554-5a29e85fc37f
	 *   Content-Type: application/json
	 * Body:
	 * {
	 *   "nome": "João Silva",
	 *   "cpf": "12345678900",
	 *   ...
	 * }
	 */
	@PostMapping("/{entityType}")
	public ResponseEntity<Map<String, Object>> create(
			@PathVariable String entityType,
			@RequestBody Map<String, Object> entityData,
			@RequestHeader("Authorization") String authorization,
			@RequestHeader("X-Tenant-Id") String tenantId) {

		log.info("POST /ecom-entities/{}: tenantId={}, data={}", entityType, tenantId, entityData);

		try {
			// Validar tipo de entidade
			if (!SUPPORTED_ENTITY_TYPES.contains(entityType)) {
				return ResponseEntity.status(HttpStatus.BAD_REQUEST)
						.body(Map.of(
								"error", "Tipo de entidade não suportado: " + entityType,
								"supportedTypes", SUPPORTED_ENTITY_TYPES
						));
			}

			// Fazer requisição ao ecom.suporte
			Map<String, Object> createdEntity = ecomSuporteClient.create(entityType, entityData, authorization, tenantId);

			log.info("create successful: entityType={}, id={}", entityType, createdEntity.get("id"));

			return ResponseEntity.status(HttpStatus.CREATED)
					.body(Map.of(
							"entityType", entityType,
							"message", "Entidade criada com sucesso",
							"data", createdEntity
					));

		} catch (Exception e) {
			log.error("Error in create: entityType={}", entityType, e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body(Map.of(
							"error", "Erro ao criar entidade: " + e.getMessage(),
							"entityType", entityType
					));
		}
	}

	/**
	 * Deleta uma entidade por ID.
	 *
	 * @param entityType Tipo da entidade
	 * @param id ID da entidade
	 * @param authorization Header Authorization
	 * @param tenantId Header X-Tenant-Id
	 * @return Confirmação de deleção
	 *
	 * Exemplo:
	 * DELETE /ecom-entities/clientes/123e4567-e89b-12d3-a456-426614174000
	 * Headers:
	 *   Authorization: Bearer eyJhbGc...
	 *   X-Tenant-Id: 9d77f828-5e8c-4807-b554-5a29e85fc37f
	 */
	@DeleteMapping("/{entityType}/{id}")
	public ResponseEntity<Map<String, Object>> delete(
			@PathVariable String entityType,
			@PathVariable String id,
			@RequestHeader("Authorization") String authorization,
			@RequestHeader("X-Tenant-Id") String tenantId) {

		log.info("DELETE /ecom-entities/{}/{}: tenantId={}", entityType, id, tenantId);

		try {
			// Validar tipo de entidade
			if (!SUPPORTED_ENTITY_TYPES.contains(entityType)) {
				return ResponseEntity.status(HttpStatus.BAD_REQUEST)
						.body(Map.of(
								"error", "Tipo de entidade não suportado: " + entityType,
								"supportedTypes", SUPPORTED_ENTITY_TYPES
						));
			}

			// Fazer requisição ao ecom.suporte
			ecomSuporteClient.delete(entityType, id, authorization, tenantId);

			log.info("delete successful: entityType={}, id={}", entityType, id);

			return ResponseEntity.status(HttpStatus.NO_CONTENT).build();

		} catch (Exception e) {
			log.error("Error in delete: entityType={}, id={}", entityType, id, e);

			// Diferenciar erro 404 vs erro 500
			if (e.getMessage() != null && e.getMessage().contains("404")) {
				return ResponseEntity.status(HttpStatus.NOT_FOUND)
						.body(Map.of(
								"error", "Entidade não encontrada",
								"entityType", entityType,
								"id", id
						));
			}

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body(Map.of(
							"error", "Erro ao deletar entidade: " + e.getMessage(),
							"entityType", entityType,
							"id", id
					));
		}
	}

	/**
	 * Endpoint de diagnóstico - lista tipos de entidades suportados.
	 *
	 * @return Lista de tipos suportados
	 *
	 * Exemplo:
	 * GET /ecom-entities/supported-types
	 */
	@GetMapping("/supported-types")
	public ResponseEntity<Map<String, Object>> getSupportedTypes() {
		return ResponseEntity.ok(Map.of(
				"supportedTypes", SUPPORTED_ENTITY_TYPES,
				"count", SUPPORTED_ENTITY_TYPES.size(),
				"description", "Tipos de entidades suportados pelo proxy ecom.suporte"
		));
	}
}
