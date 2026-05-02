package com.yc.robot.core.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yc.robot.adapter.outbound.redis.SpecificationLoader;
import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.spec.EntitySpec;
import com.yc.robot.core.domain.spec.EventSpec;
import com.yc.robot.core.parser.ReadModelParser;
import com.yc.robot.core.parser.WriteModelParser;
import com.yc.robot.core.validator.SpecificationValidator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Serviço orquestrador de especificações CQRS/BPMN.
 *
 * Responsabilidades:
 * 1. Carregar especificações do Redis (via SpecificationLoader)
 * 2. Parsear write model e read model (via WriteModelParser e ReadModelParser)
 * 3. Validar consistência entre write/read models (via SpecificationValidator)
 * 4. Manter AggregateSpecification em memória (stateful, thread-safe)
 * 5. Fornecer API de consulta para descoberta de bounded contexts, agregados, comandos
 *
 * Thread-safety: Usa ReadWriteLock para permitir múltiplas leituras concorrentes
 * e escrita exclusiva (loadSpecifications).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpecificationService {

	private final SpecificationLoader specLoader;
	private final WriteModelParser writeModelParser;
	private final ReadModelParser readModelParser;
	private final SpecificationValidator validator;

	// Estado (thread-safe)
	private volatile AggregateSpecification currentSpec;
	private volatile boolean loaded = false;
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	// Keys usadas no último carregamento (para referência)
	private String lastWriteModelKey;
	private String lastReadModelKey;

	/**
	 * Carrega especificações CQRS/BPMN do Redis.
	 *
	 * Processo:
	 * 1. Carrega JSONs do Redis (write model + read model)
	 * 2. Parseia write model → AggregateSpecification
	 * 3. Parseia read model → EntitySpec
	 * 4. Associa EntitySpec ao AggregateSpecification
	 * 5. Valida consistência write/read model
	 * 6. Armazena em memória (substitui especificações anteriores)
	 *
	 * @param writeModelKey Chave Redis do write model (ex: ENGINE:persistence:cqrs:SETUP-TO:tenant:wm)
	 * @param readModelKey  Chave Redis do read model (ex: ENGINE:persistence:SETUP-TO:tenant)
	 * @throws RuntimeException se falhar carregamento ou validação
	 */
	public void loadSpecifications(String writeModelKey, String readModelKey) {
		lock.writeLock().lock();
		try {
			log.info("Carregando especificações: writeModelKey={}, readModelKey={}", writeModelKey, readModelKey);

			// 1. Carregar JSONs do Redis
			JsonNode writeModelJson = specLoader.loadWriteModel(writeModelKey);
			JsonNode readModelJson = specLoader.loadReadModel(readModelKey);

			if (writeModelJson == null) {
				throw new RuntimeException("Write model não encontrado no Redis: " + writeModelKey);
			}
			if (readModelJson == null) {
				throw new RuntimeException("Read model não encontrado no Redis: " + readModelKey);
			}

			log.debug("JSONs carregados com sucesso do Redis");

			// 2. Parsear write model
			AggregateSpecification aggSpec = writeModelParser.parse(writeModelJson);
			log.info("Write model parseado: {}", aggSpec.getFullQualifiedName());

			// 3. Parsear read model (nome da entidade = aggregateType)
			String entityName = aggSpec.getAggregateType();
			EntitySpec entitySpec = readModelParser.parse(readModelJson, entityName);
			log.info("Read model parseado: entidade={}, atributos={}", entityName, entitySpec.getAttributes().size());

			// 4. Associar EntitySpec ao AggregateSpecification
			aggSpec.setReadModelEntity(entitySpec);

			// 5. Validar consistência write/read model
			validator.validate(aggSpec);
			log.info("Validação de consistência concluída com sucesso");

			// 6. Armazenar em memória (substitui especificações anteriores)
			this.currentSpec = aggSpec;
			this.loaded = true;
			this.lastWriteModelKey = writeModelKey;
			this.lastReadModelKey = readModelKey;

			log.info("Especificações carregadas e validadas com sucesso: {} comandos, {} eventos, {} atributos",
					aggSpec.getCommands().size(),
					aggSpec.getEvents().size(),
					entitySpec.getAttributes().size());

		} catch (Exception e) {
			log.error("Falha ao carregar especificações: {}", e.getMessage(), e);
			this.loaded = false;
			this.currentSpec = null;
			throw new RuntimeException("Falha ao carregar especificações: " + e.getMessage(), e);
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna a especificação completa do agregado carregado.
	 *
	 * @return AggregateSpecification ou null se não carregado
	 */
	public AggregateSpecification getCurrentSpec() {
		lock.readLock().lock();
		try {
			return currentSpec;
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Verifica se há especificações carregadas.
	 *
	 * @return true se há specs carregadas e validadas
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
			if (!loaded || currentSpec == null) {
				return Map.of(
						"loaded", false,
						"message", "Nenhuma especificação carregada");
			}

			return Map.of(
					"loaded", true,
					"writeModelKey", lastWriteModelKey != null ? lastWriteModelKey : "N/A",
					"readModelKey", lastReadModelKey != null ? lastReadModelKey : "N/A",
					"orgName", currentSpec.getOrgName(),
					"projectName", currentSpec.getProjectName(),
					"boundedContext", currentSpec.getBoundedContextName(),
					"aggregate", currentSpec.getAggregateType(),
					"commandCount", currentSpec.getCommands().size(),
					"eventCount", currentSpec.getEvents().size(),
					"attributeCount", currentSpec.getReadModelEntity().getAttributes().size());

		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna lista de bounded contexts disponíveis.
	 * Como exp-robot carrega 1 agregado por vez, retorna lista com 1 item.
	 *
	 * @return Lista com bounded context do agregado carregado
	 * @throws IllegalStateException se specs não carregadas
	 */
	public List<String> getBoundedContexts() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return List.of(currentSpec.getBoundedContextName());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna mapa de agregados por bounded context.
	 * Como exp-robot carrega 1 agregado por vez, retorna mapa com 1 entrada.
	 *
	 * @return Map: boundedContext → List<aggregateType>
	 * @throws IllegalStateException se specs não carregadas
	 */
	public Map<String, List<String>> getAggregates() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return Map.of(currentSpec.getBoundedContextName(), List.of(currentSpec.getAggregateType()));
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna lista de nomes de comandos disponíveis.
	 *
	 * @return Lista de nomes de comandos (ex: ["solicitar", "ajustar", "confirmar"])
	 * @throws IllegalStateException se specs não carregadas
	 */
	public List<String> getCommandNames() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return new ArrayList<>(currentSpec.getCommands().keySet());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna especificação de um comando específico.
	 *
	 * @param commandName Nome do comando
	 * @return CommandSpec ou null se não encontrado
	 * @throws IllegalStateException se specs não carregadas
	 */
	public CommandSpec getCommandSpec(String commandName) {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return currentSpec.getCommand(commandName);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna lista de tipos de eventos disponíveis.
	 *
	 * @return Lista de tipos de eventos (ex: ["SOLICITADO", "AJUSTADO"])
	 * @throws IllegalStateException se specs não carregadas
	 */
	public List<String> getEventTypes() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return new ArrayList<>(currentSpec.getEvents().keySet());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna especificação de um evento específico.
	 *
	 * @param eventType Tipo do evento
	 * @return EventSpec ou null se não encontrado
	 * @throws IllegalStateException se specs não carregadas
	 */
	public EventSpec getEventSpec(String eventType) {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return currentSpec.getEvent(eventType);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna especificação da entidade do read model.
	 *
	 * @return EntitySpec
	 * @throws IllegalStateException se specs não carregadas
	 */
	public EntitySpec getReadModelEntity() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return currentSpec.getReadModelEntity();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna todos os estados possíveis do agregado (todos endState dos comandos).
	 *
	 * @return Lista de estados (ex: ["SOLICITADO", "AJUSTADO", "CONFIRMADO"])
	 * @throws IllegalStateException se specs não carregadas
	 */
	public List<String> getAllStates() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			return currentSpec.getCommands().values().stream()
					.map(CommandSpec::getEndState)
					.filter(state -> state != null && !state.isBlank())
					.distinct()
					.collect(Collectors.toList());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna mapa completo de comandos agrupados por bounded context e agregado.
	 * Formato: {boundedContext}.{aggregate} → List<commandName>
	 *
	 * @return Map: "assistencia.atendimento" → ["solicitar", "ajustar", ...]
	 * @throws IllegalStateException se specs não carregadas
	 */
	public Map<String, List<String>> getCommandsByAggregate() {
		lock.readLock().lock();
		try {
			ensureLoaded();
			String key = currentSpec.getFullQualifiedName();
			List<String> commands = new ArrayList<>(currentSpec.getCommands().keySet());
			return Map.of(key, commands);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Limpa especificações carregadas da memória.
	 */
	public void clear() {
		lock.writeLock().lock();
		try {
			log.info("Limpando especificações carregadas");
			this.currentSpec = null;
			this.loaded = false;
			this.lastWriteModelKey = null;
			this.lastReadModelKey = null;
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Valida que especificações estão carregadas.
	 *
	 * @throws IllegalStateException se specs não carregadas
	 */
	private void ensureLoaded() {
		if (!loaded || currentSpec == null) {
			throw new IllegalStateException(
					"Especificações não carregadas. Use POST /specs/load para carregar especificações do Redis.");
		}
	}
}
