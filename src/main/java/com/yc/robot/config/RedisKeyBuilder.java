package com.yc.robot.config;

import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Construtor de chaves Redis para especificações CQRS e entity schemas.
 *
 * Padrões de chaves:
 * - Write Model (CQRS): ENGINE:persistence:cqrs:SETUP-TO:{tenantId}:wm
 * - Read Model (CQRS): ENGINE:persistence:SETUP-TO:{tenantId}
 * - Entity Schema: ENGINE:persistence:SETUP-TO:{tenantId}
 *
 * IMPORTANTE: Os prefixos são fixos e centralizados aqui para facilitar
 * manutenção futura caso o padrão de nomenclatura evolua.
 */
@Slf4j
@Component
public class RedisKeyBuilder {

	// Prefixos fixos (constantes)
	private static final String WRITE_MODEL_PREFIX = "ENGINE:persistence:cqrs:SETUP-TO:";
	private static final String WRITE_MODEL_SUFFIX = ":wm";
	private static final String READ_MODEL_PREFIX = "ENGINE:persistence:SETUP-TO:";

	/**
	 * Constrói chave Redis do write model (CQRS).
	 *
	 * Formato: ENGINE:persistence:cqrs:SETUP-TO:{tenantId}:wm
	 *
	 * @param tenantId ID do tenant (UUID)
	 * @return Chave completa do write model
	 * @throws IllegalArgumentException se tenantId for null ou vazio
	 */
	public String buildWriteModelKey(String tenantId) {
		validateTenantId(tenantId, "write model");

		String key = WRITE_MODEL_PREFIX + tenantId + WRITE_MODEL_SUFFIX;
		log.debug("Write model key construída: {}", key);

		return key;
	}

	/**
	 * Constrói chave Redis do read model (CQRS).
	 *
	 * Formato: ENGINE:persistence:SETUP-TO:{tenantId}
	 *
	 * @param tenantId ID do tenant (UUID)
	 * @return Chave completa do read model
	 * @throws IllegalArgumentException se tenantId for null ou vazio
	 */
	public String buildReadModelKey(String tenantId) {
		validateTenantId(tenantId, "read model");

		String key = READ_MODEL_PREFIX + tenantId;
		log.debug("Read model key construída: {}", key);

		return key;
	}

	/**
	 * Constrói chave Redis do entity schema (entidades convencionais).
	 *
	 * Formato: ENGINE:persistence:SETUP-TO:{tenantId}
	 *
	 * NOTA: Entity schema usa o mesmo padrão do read model, mas
	 * mantemos método separado para clareza semântica.
	 *
	 * @param tenantId ID do tenant (UUID)
	 * @return Chave completa do entity schema
	 * @throws IllegalArgumentException se tenantId for null ou vazio
	 */
	public String buildEntitySchemaKey(String tenantId) {
		validateTenantId(tenantId, "entity schema");

		String key = READ_MODEL_PREFIX + tenantId;
		log.debug("Entity schema key construída: {}", key);

		return key;
	}

	/**
	 * Valida tenant ID.
	 *
	 * @param tenantId ID do tenant
	 * @param context Contexto da validação (para mensagem de erro)
	 * @throws IllegalArgumentException se tenantId inválido
	 */
	private void validateTenantId(String tenantId, String context) {
		if (tenantId == null || tenantId.isBlank()) {
			throw new IllegalArgumentException(
					String.format("Tenant ID não pode ser null ou vazio para %s", context));
		}
	}
}
