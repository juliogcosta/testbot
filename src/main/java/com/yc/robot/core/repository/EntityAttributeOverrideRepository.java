package com.yc.robot.core.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;

import com.yc.robot.core.domain.override.EntityAttributeOverride;

import lombok.extern.slf4j.Slf4j;

/**
 * Repositório em memória para armazenar ajustes de atributos de entidades.
 *
 * Thread-safe: usa ConcurrentHashMap.
 *
 * Estrutura:
 * - Chave: {tenantId}:{entityName}:{attributePath}
 * - Valor: EntityAttributeOverride
 *
 * Exemplos de chaves:
 * - "3b18...815:cliente:whatsapp"
 * - "3b18...815:cliente:endereco"
 * - "3b18...815:prestador:docfiscal"
 *
 * IMPORTANTE: Dados são perdidos ao reiniciar aplicação (não persiste em disco).
 */
@Slf4j
@Repository
public class EntityAttributeOverrideRepository {

	// Mapa thread-safe: chave → override
	private final Map<String, EntityAttributeOverride> overrides = new ConcurrentHashMap<>();

	/**
	 * Registra um override de atributo.
	 *
	 * @param override Override a registrar
	 */
	public void register(EntityAttributeOverride override) {
		String key = override.getKey();
		overrides.put(key, override);
		log.info("Override registrado: {} → {} (tipo: {})", key,
				override.getOverrideValue().getClass().getSimpleName(),
				override.getOverrideValue());
	}

	/**
	 * Registra múltiplos overrides de uma vez.
	 *
	 * @param overrideList Lista de overrides
	 */
	public void registerAll(List<EntityAttributeOverride> overrideList) {
		overrideList.forEach(this::register);
		log.info("Registrados {} overrides em batch", overrideList.size());
	}

	/**
	 * Retorna override para um atributo específico.
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade
	 * @param attributePath Caminho do atributo
	 * @return Override ou null se não existe
	 */
	public EntityAttributeOverride getOverride(String tenantId, String entityName, String attributePath) {
		String key = String.format("%s:%s:%s", tenantId, entityName, attributePath);
		EntityAttributeOverride override = overrides.get(key);

		if (override != null) {
			log.debug("Override encontrado para {}: {}", key, override.getOverrideValue());
		}

		return override;
	}

	/**
	 * Verifica se existe override para um atributo.
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade
	 * @param attributePath Caminho do atributo
	 * @return true se existe override
	 */
	public boolean hasOverride(String tenantId, String entityName, String attributePath) {
		String key = String.format("%s:%s:%s", tenantId, entityName, attributePath);
		return overrides.containsKey(key);
	}

	/**
	 * Retorna todos os overrides de uma entidade.
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade
	 * @return Lista de overrides
	 */
	public List<EntityAttributeOverride> getOverridesByEntity(String tenantId, String entityName) {
		String prefix = String.format("%s:%s:", tenantId, entityName);

		return overrides.values().stream()
				.filter(o -> o.getKey().startsWith(prefix))
				.collect(Collectors.toList());
	}

	/**
	 * Retorna todos os overrides de um tenant.
	 *
	 * @param tenantId Tenant ID
	 * @return Lista de overrides
	 */
	public List<EntityAttributeOverride> getOverridesByTenant(String tenantId) {
		String prefix = tenantId + ":";

		return overrides.values().stream()
				.filter(o -> o.getKey().startsWith(prefix))
				.collect(Collectors.toList());
	}

	/**
	 * Retorna todos os overrides registrados.
	 *
	 * @return Lista de todos os overrides
	 */
	public List<EntityAttributeOverride> getAllOverrides() {
		return new ArrayList<>(overrides.values());
	}

	/**
	 * Remove override de um atributo específico.
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade
	 * @param attributePath Caminho do atributo
	 * @return true se removido, false se não existia
	 */
	public boolean removeOverride(String tenantId, String entityName, String attributePath) {
		String key = String.format("%s:%s:%s", tenantId, entityName, attributePath);
		EntityAttributeOverride removed = overrides.remove(key);

		if (removed != null) {
			log.info("Override removido: {}", key);
			return true;
		}

		return false;
	}

	/**
	 * Remove todos os overrides de uma entidade.
	 *
	 * @param tenantId Tenant ID
	 * @param entityName Nome da entidade
	 * @return Número de overrides removidos
	 */
	public int removeOverridesByEntity(String tenantId, String entityName) {
		List<EntityAttributeOverride> toRemove = getOverridesByEntity(tenantId, entityName);
		toRemove.forEach(o -> overrides.remove(o.getKey()));

		log.info("Removidos {} overrides da entidade {}:{}", toRemove.size(), tenantId, entityName);
		return toRemove.size();
	}

	/**
	 * Remove todos os overrides de um tenant.
	 *
	 * @param tenantId Tenant ID
	 * @return Número de overrides removidos
	 */
	public int removeOverridesByTenant(String tenantId) {
		List<EntityAttributeOverride> toRemove = getOverridesByTenant(tenantId);
		toRemove.forEach(o -> overrides.remove(o.getKey()));

		log.info("Removidos {} overrides do tenant {}", toRemove.size(), tenantId);
		return toRemove.size();
	}

	/**
	 * Limpa todos os overrides.
	 */
	public void clear() {
		int count = overrides.size();
		overrides.clear();
		log.info("Todos os overrides limpos ({} registros)", count);
	}

	/**
	 * Retorna estatísticas sobre overrides.
	 *
	 * @return Map com estatísticas
	 */
	public Map<String, Object> getStats() {
		long totalOverrides = overrides.size();
		long uniqueTenants = overrides.values().stream()
				.map(EntityAttributeOverride::getTenantId)
				.distinct()
				.count();
		long uniqueEntities = overrides.values().stream()
				.map(o -> o.getTenantId() + ":" + o.getEntityName())
				.distinct()
				.count();

		return Map.of(
				"totalOverrides", totalOverrides,
				"uniqueTenants", uniqueTenants,
				"uniqueEntities", uniqueEntities);
	}
}
