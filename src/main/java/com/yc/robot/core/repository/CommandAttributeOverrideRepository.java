package com.yc.robot.core.repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yc.robot.config.ApplicationProperties;
import com.yc.robot.core.domain.override.CommandAttributeOverride;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Repositório de overrides de atributos para comandos CQRS.
 *
 * Funcionalidades:
 * - Armazenamento em memória (thread-safe com ConcurrentHashMap + ReadWriteLock)
 * - Persistência em JSON por tenant: ./data/command-overrides-{tenantId}.json
 * - Carregamento automático no startup (se arquivo existe)
 * - Salvamento após cada modificação
 *
 * Chave de busca:
 * {tenantId}:{orgName}.{projectName}:{boundedContext}.{aggregateName}:{commandName}
 *
 * Exemplo:
 * "9d77...37f:yc.ecomigo:assistencia.atendimento:solicitar"
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class CommandAttributeOverrideRepository {

	private final ApplicationProperties properties;
	private final ObjectMapper objectMapper;

	// Mapa: key → CommandAttributeOverride
	private final Map<String, CommandAttributeOverride> overrides = new ConcurrentHashMap<>();
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	@PostConstruct
	public void init() {
		log.info("CommandAttributeOverrideRepository inicializado");
		objectMapper.registerModule(new JavaTimeModule()); // ← Adicionar esta linha
		objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS); // Opcional: ISO-8601

	}

	/**
	 * Registra ou atualiza override de comando.
	 *
	 * @param override Override a ser registrado
	 */
	public void registerOverride(CommandAttributeOverride override) {
		lock.writeLock().lock();
		try {
			String key = override.getKey();

			// Se override já existe, atualizar timestamp
			if (overrides.containsKey(key)) {
				override.touch();
				log.info("Atualizando override existente: {}", key);
			} else {
				log.info("Registrando novo override: {}", key);
			}

			overrides.put(key, override);

			// Salvar em arquivo (por tenant)
			saveToFile(override.getTenantId());

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna override para um comando específico.
	 *
	 * @param tenantId Tenant ID
	 * @param orgName Nome da organização
	 * @param projectName Nome do projeto
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @return Override ou null se não existe
	 */
	public CommandAttributeOverride getOverride(
			String tenantId,
			String orgName,
			String projectName,
			String boundedContext,
			String aggregateName,
			String commandName) {

		lock.readLock().lock();
		try {
			String key = buildKey(tenantId, orgName, projectName, boundedContext, aggregateName, commandName);
			CommandAttributeOverride override = overrides.get(key);

			log.debug("getOverride({}): {}", key, override != null ? "encontrado" : "não encontrado");
			return override;

		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Verifica se existe override para um comando específico.
	 *
	 * @param tenantId Tenant ID
	 * @param orgName Nome da organização
	 * @param projectName Nome do projeto
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @return true se existe override
	 */
	public boolean hasOverride(
			String tenantId,
			String orgName,
			String projectName,
			String boundedContext,
			String aggregateName,
			String commandName) {

		lock.readLock().lock();
		try {
			String key = buildKey(tenantId, orgName, projectName, boundedContext, aggregateName, commandName);
			return overrides.containsKey(key);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Remove override de comando.
	 *
	 * @param tenantId Tenant ID
	 * @param orgName Nome da organização
	 * @param projectName Nome do projeto
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @return true se override foi removido
	 */
	public boolean removeOverride(
			String tenantId,
			String orgName,
			String projectName,
			String boundedContext,
			String aggregateName,
			String commandName) {

		lock.writeLock().lock();
		try {
			String key = buildKey(tenantId, orgName, projectName, boundedContext, aggregateName, commandName);
			CommandAttributeOverride removed = overrides.remove(key);

			if (removed != null) {
				log.info("Override removido: {}", key);
				saveToFile(tenantId);
				return true;
			}

			log.warn("Tentativa de remover override inexistente: {}", key);
			return false;

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna todos os overrides de um tenant.
	 *
	 * @param tenantId Tenant ID
	 * @return Lista de overrides
	 */
	public List<CommandAttributeOverride> getAllOverridesByTenant(String tenantId) {
		lock.readLock().lock();
		try {
			return overrides.values().stream()
					.filter(override -> tenantId.equals(override.getTenantId()))
					.collect(Collectors.toList());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Limpa todos os overrides de um tenant.
	 *
	 * @param tenantId Tenant ID
	 */
	public void clearByTenant(String tenantId) {
		lock.writeLock().lock();
		try {
			List<String> keysToRemove = overrides.values().stream()
					.filter(override -> tenantId.equals(override.getTenantId()))
					.map(CommandAttributeOverride::getKey)
					.collect(Collectors.toList());

			keysToRemove.forEach(overrides::remove);

			log.info("Overrides removidos para tenant {}: {} registros", tenantId, keysToRemove.size());

			saveToFile(tenantId);

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Limpa todos os overrides (todos os tenants).
	 */
	public void clearAll() {
		lock.writeLock().lock();
		try {
			overrides.clear();
			log.info("Todos os overrides removidos");
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Salva overrides de um tenant em arquivo JSON.
	 *
	 * @param tenantId Tenant ID
	 */
	public void saveToFile(String tenantId) {
		lock.readLock().lock();
		try {
			Path filePath = getFilePath(tenantId);

			// Filtrar overrides do tenant
			List<CommandAttributeOverride> tenantOverrides = overrides.values().stream()
					.filter(override -> tenantId.equals(override.getTenantId()))
					.collect(Collectors.toList());

			// Criar diretório se não existir
			Files.createDirectories(filePath.getParent());

			// Serializar para JSON
			String json = objectMapper.writerWithDefaultPrettyPrinter()
					.writeValueAsString(tenantOverrides);

			Files.writeString(filePath, json);

			log.debug("Overrides salvos em: {} ({} registros)", filePath.toAbsolutePath(), tenantOverrides.size());

		} catch (IOException e) {
			log.error("Erro ao salvar overrides em arquivo: {}", e.getMessage(), e);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Carrega overrides de um tenant de arquivo JSON.
	 *
	 * @param tenantId Tenant ID
	 */
	public void loadFromFile(String tenantId) {
		lock.writeLock().lock();
		try {
			Path filePath = getFilePath(tenantId);

			if (!Files.exists(filePath)) {
				log.info("Arquivo de overrides não encontrado: {}. Iniciando sem overrides para tenant {}.",
						filePath.toAbsolutePath(), tenantId);
				return;
			}

			log.info("Carregando overrides de: {}", filePath.toAbsolutePath());

			String content = Files.readString(filePath);
			TypeReference<List<CommandAttributeOverride>> typeRef = new TypeReference<>() {
			};

			List<CommandAttributeOverride> loadedOverrides = objectMapper.readValue(content, typeRef);

			// Remover overrides antigos do tenant
			overrides.values().removeIf(override -> tenantId.equals(override.getTenantId()));

			// Adicionar overrides carregados
			for (CommandAttributeOverride override : loadedOverrides) {
				overrides.put(override.getKey(), override);
			}

			log.info("Overrides carregados para tenant {}: {} registros", tenantId, loadedOverrides.size());

		} catch (IOException e) {
			log.error("Erro ao carregar overrides de arquivo: {}", e.getMessage(), e);
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna path do arquivo de overrides para um tenant.
	 *
	 * Formato: ./data/command-overrides-{tenantId}.json
	 */
	private Path getFilePath(String tenantId) {
		String dataDir = properties.getDataDir();
		String fileName = String.format("command-overrides-%s.json", tenantId);
		return Paths.get(dataDir, fileName);
	}

	/**
	 * Constrói chave de busca.
	 *
	 * @return Chave no formato: {tenantId}:{orgName}.{projectName}:{boundedContext}.{aggregateName}:{commandName}
	 */
	private String buildKey(
			String tenantId,
			String orgName,
			String projectName,
			String boundedContext,
			String aggregateName,
			String commandName) {

		return String.format("%s:%s.%s:%s.%s:%s",
				tenantId,
				orgName,
				projectName,
				boundedContext,
				aggregateName,
				commandName);
	}
}
