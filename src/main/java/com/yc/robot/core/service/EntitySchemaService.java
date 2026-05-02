package com.yc.robot.core.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yc.robot.adapter.outbound.redis.EntitySchemaLoader;
import com.yc.robot.core.domain.entity.EntityAttribute;
import com.yc.robot.core.domain.entity.EntityDefinition;
import com.yc.robot.core.domain.entity.EntitySchema;
import com.yc.robot.core.parser.EntitySchemaParser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Serviço orquestrador de schemas de entidades.
 *
 * Responsabilidades:
 * 1. Carregar schema do Redis (via EntitySchemaLoader)
 * 2. Parsear schema (via EntitySchemaParser)
 * 3. Manter EntitySchema em memória (stateful, thread-safe)
 * 4. Fornecer API de consulta para descoberta de entidades e atributos
 *
 * Thread-safety: Usa ReadWriteLock para permitir múltiplas leituras concorrentes
 * e escrita exclusiva (loadSchema).
 *
 * Similar ao SpecificationService, mas para entidades convencionais.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EntitySchemaService {

	private final EntitySchemaLoader schemaLoader;
	private final EntitySchemaParser schemaParser;

	// Estado (thread-safe)
	private volatile EntitySchema currentSchema;
	private volatile boolean loaded = false;
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	// Chave Redis usada no último carregamento
	private String lastSchemaKey;

	/**
	 * Carrega schema de entidades do Redis.
	 *
	 * Processo:
	 * 1. Carrega JSON do Redis (via EntitySchemaLoader)
	 * 2. Parseia JSON em EntitySchema (via EntitySchemaParser)
	 * 3. Armazena em memória (substitui schema anterior)
	 *
	 * @param schemaKey Chave Redis (ex: ENGINE:persistence:SETUP-TO:38d3c643-4e7f-379b-88bd-8e450e40961c)
	 * @param tenantId Tenant ID
	 * @throws RuntimeException se falhar carregamento ou parsing
	 */
	public void loadSchema(String schemaKey, String tenantId) {
		lock.writeLock().lock();
		try {
			log.info("Carregando entity schema: schemaKey={}, tenantId={}", schemaKey, tenantId);

			// 1. Carregar JSON do Redis
			JsonNode schemaJson = schemaLoader.loadEntitySchema(schemaKey);

			if (schemaJson == null) {
				throw new RuntimeException("Entity schema não encontrado no Redis: " + schemaKey);
			}

			log.debug("JSON carregado com sucesso do Redis");

			// 2. Parsear JSON em EntitySchema
			EntitySchema schema = schemaParser.parse(schemaJson, tenantId, schemaKey);
			log.info("Entity schema parseado: schemaName={}, entities={}, totalAttributes={}",
					schema.getSchemaName(), schema.getEntityCount(), schema.getTotalAttributeCount());

			// 3. Armazenar em memória
			this.currentSchema = schema;
			this.loaded = true;
			this.lastSchemaKey = schemaKey;

			log.info("Entity schema carregado e armazenado com sucesso: {} entidades",
					schema.getEntityCount());

		} catch (Exception e) {
			log.error("Falha ao carregar entity schema: {}", e.getMessage(), e);
			this.loaded = false;
			this.currentSchema = null;
			throw new RuntimeException("Falha ao carregar entity schema: " + e.getMessage(), e);
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna schema completo carregado.
	 *
	 * @return EntitySchema ou null se não carregado
	 */
	public EntitySchema getCurrentSchema() {
		lock.readLock().lock();
		try {
			return currentSchema;
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Verifica se há schema carregado.
	 *
	 * @return true se há schema carregado
	 */
	public boolean isLoaded() {
		lock.readLock().lock();
		try {
			return loaded;
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna informações sobre o carregamento atual.
	 *
	 * @return Map com informações de status
	 */
	public Map<String, Object> getLoadInfo() {
		lock.readLock().lock();
		try {
			if (!loaded || currentSchema == null) {
				return Map.of(
						"loaded", false,
						"message", "Nenhum schema carregado");
			}

			return Map.of(
					"loaded", true,
					"schemaKey", lastSchemaKey != null ? lastSchemaKey : "N/A",
					"schemaName", currentSchema.getSchemaName(),
					"tenantId", currentSchema.getTenantId(),
					"entityCount", currentSchema.getEntityCount(),
					"totalAttributes", currentSchema.getTotalAttributeCount(),
					"loadedAt", currentSchema.getLoadedAt().toString());

		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna lista de nomes de entidades disponíveis.
	 *
	 * @return Lista de nomes de entidades
	 * @throws IllegalStateException se schema não carregado
	 */
	public List<String> getEntityNames() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return currentSchema.getEntityNames();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna definição de uma entidade específica.
	 *
	 * @param entityName Nome da entidade (ex: "cliente")
	 * @return EntityDefinition ou null se não encontrada
	 * @throws IllegalStateException se schema não carregado
	 */
	public EntityDefinition getEntityDefinition(String entityName) {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return currentSchema.getEntity(entityName);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna lista de atributos obrigatórios de uma entidade.
	 *
	 * @param entityName Nome da entidade
	 * @return Lista de atributos obrigatórios (exclui metadados)
	 * @throws IllegalStateException se schema não carregado ou entidade não encontrada
	 */
	public List<EntityAttribute> getRequiredAttributes(String entityName) {
		lock.readLock().lock();
		try {
			ensureLoaded();
			EntityDefinition entityDef = currentSchema.getEntity(entityName);
			if (entityDef == null) {
				throw new IllegalStateException("Entidade não encontrada: " + entityName);
			}
			return entityDef.getRequiredAttributes();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna lista de atributos opcionais de uma entidade.
	 *
	 * @param entityName Nome da entidade
	 * @return Lista de atributos opcionais (exclui metadados)
	 * @throws IllegalStateException se schema não carregado ou entidade não encontrada
	 */
	public List<EntityAttribute> getOptionalAttributes(String entityName) {
		lock.readLock().lock();
		try {
			ensureLoaded();
			EntityDefinition entityDef = currentSchema.getEntity(entityName);
			if (entityDef == null) {
				throw new IllegalStateException("Entidade não encontrada: " + entityName);
			}
			return entityDef.getOptionalAttributes();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna mapa de informações sobre entidades.
	 *
	 * @return Map: entityName → {attributeCount, requiredCount, optionalCount}
	 * @throws IllegalStateException se schema não carregado
	 */
	public Map<String, Map<String, Object>> getEntitiesInfo() {
		lock.readLock().lock();
		try {
			ensureLoaded();

			return currentSchema.getEntities().entrySet().stream()
					.collect(Collectors.toMap(
							Map.Entry::getKey,
							entry -> {
								EntityDefinition entityDef = entry.getValue();
								return Map.of(
										"attributes", entityDef.getAttributes().size(),
										"requiredAttributes", entityDef.getRequiredAttributes().stream()
												.map(EntityAttribute::getName)
												.collect(Collectors.toList()),
										"optionalAttributes", entityDef.getOptionalAttributes().stream()
												.map(EntityAttribute::getName)
												.collect(Collectors.toList()));
							}));

		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Limpa schema carregado da memória.
	 */
	public void clear() {
		lock.writeLock().lock();
		try {
			log.info("Limpando entity schema carregado");
			this.currentSchema = null;
			this.loaded = false;
			this.lastSchemaKey = null;
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Valida que schema está carregado.
	 *
	 * @throws IllegalStateException se schema não carregado
	 */
	private void ensureLoaded() {
		if (!loaded || currentSchema == null) {
			throw new IllegalStateException(
					"Entity schema não carregado. Use POST /entities/schemas/load para carregar schema do Redis.");
		}
	}
}
