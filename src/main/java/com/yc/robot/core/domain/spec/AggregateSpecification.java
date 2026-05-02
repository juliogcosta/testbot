package com.yc.robot.core.domain.spec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Especificação completa de um agregado CQRS/BPMN.
 *
 * Agrega informações de:
 * - Write Model (comandos, eventos, org, project, schemas, tenantId)
 * - Read Model (projeção/entidade do PostgreSQL)
 *
 * Representa a união de write e read models para um agregado específico,
 * permitindo validação de consistência e geração de payloads.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AggregateSpecification {

	// ==================== Metadados do Agregado ====================

	/**
	 * Nome da organização (ex: "yc")
	 */
	private String orgName;

	/**
	 * Nome do projeto (ex: "ecomigo")
	 */
	private String projectName;

	/**
	 * Nome do bounded context (ex: "assistencia", "suporte", "financeiro")
	 */
	private String boundedContextName;

	/**
	 * Descrição do bounded context (extraída de boundedContext.comment)
	 */
	private String boundedContextComment;

	/**
	 * Tipo do agregado (ex: "atendimento", "cliente", "pedido")
	 */
	private String aggregateType;

	/**
	 * Nome do schema do write model no PostgreSQL (ex: "ae_db.client")
	 */
	private String writeModelSchema;

	/**
	 * Nome do schema do read model no PostgreSQL (ex: "assistencia")
	 */
	private String readModelSchema;

	/**
	 * Tenant ID para o write model (UUID).
	 * Identifica a organização/tenant no ambiente multi-tenant.
	 */
	private String writeModelTenantId;

	/**
	 * Tenant ID para o read model (UUID).
	 * Normalmente é o mesmo do write model.
	 */
	private String readModelTenantId;

	// ==================== Write Model (Comandos e Eventos) ====================

	/**
	 * Todos os comandos do agregado (Map: nome do comando → especificação).
	 * Ex: {"solicitar": CommandSpec, "ajustar": CommandSpec, ...}
	 */
	@Builder.Default
	private Map<String, CommandSpec> commands = new HashMap<>();

	/**
	 * Todos os eventos do agregado (Map: tipo do evento → especificação).
	 * Ex: {"SOLICITADO": EventSpec, "AJUSTADO": EventSpec, ...}
	 */
	@Builder.Default
	private Map<String, EventSpec> events = new HashMap<>();

	// ==================== Read Model (Projeção) ====================

	/**
	 * Especificação da entidade do read model (projeção no PostgreSQL).
	 * Representa a estrutura da tabela onde o agregado é projetado.
	 *
	 * IMPORTANTE: O atributo "aggregateid" da entidade corresponde ao UUID
	 * do agregado no write model. É a chave que liga write model ao read model.
	 */
	private EntitySpec readModelEntity;

	// ==================== Métodos Utilitários ====================

	/**
	 * Retorna o nome qualificado completo do agregado.
	 * Formato: "{boundedContext}.{aggregateType}"
	 *
	 * @return String (ex: "assistencia.atendimento")
	 */
	public String getFullQualifiedName() {
		return boundedContextName + "." + aggregateType;
	}

	/**
	 * Retorna todos os estados possíveis do agregado (todos endState dos comandos).
	 *
	 * @return Lista de estados (ex: ["SOLICITADO", "AJUSTADO", "CONFIRMADO", ...])
	 */
	public List<String> getAllStates() {
		return commands.values().stream()
				.map(CommandSpec::getEndState)
				.filter(state -> state != null && !state.isBlank())
				.distinct()
				.collect(Collectors.toList());
	}

	/**
	 * Retorna especificação de um comando pelo nome.
	 *
	 * @param name Nome do comando (ex: "solicitar", "ajustar")
	 * @return CommandSpec ou null se não encontrado
	 */
	public CommandSpec getCommand(String name) {
		return commands.get(name);
	}

	/**
	 * Retorna lista de nomes de todos os comandos.
	 *
	 * @return Lista de nomes (ex: ["solicitar", "ajustar", "confirmar", ...])
	 */
	public List<String> getCommandNames() {
		return new ArrayList<>(commands.keySet());
	}

	/**
	 * Retorna especificação de um evento pelo tipo.
	 *
	 * @param type Tipo do evento (ex: "SOLICITADO", "AJUSTADO")
	 * @return EventSpec ou null se não encontrado
	 */
	public EventSpec getEvent(String type) {
		return events.get(type);
	}

	/**
	 * Retorna lista de tipos de todos os eventos.
	 *
	 * @return Lista de tipos (ex: ["SOLICITADO", "AJUSTADO", "CONFIRMADO", ...])
	 */
	public List<String> getEventTypes() {
		return new ArrayList<>(events.keySet());
	}

	/**
	 * Verifica se o agregado possui um comando com o nome especificado.
	 *
	 * @param name Nome do comando
	 * @return true se o comando existe
	 */
	public boolean hasCommand(String name) {
		return commands.containsKey(name);
	}

	/**
	 * Verifica se o agregado possui um evento com o tipo especificado.
	 *
	 * @param type Tipo do evento
	 * @return true se o evento existe
	 */
	public boolean hasEvent(String type) {
		return events.containsKey(type);
	}

	/**
	 * Adiciona um comando ao agregado.
	 *
	 * @param cmdSpec Especificação do comando
	 */
	public void addCommand(CommandSpec cmdSpec) {
		if (cmdSpec != null && cmdSpec.getName() != null) {
			commands.put(cmdSpec.getName(), cmdSpec);
		}
	}

	/**
	 * Adiciona um evento ao agregado.
	 *
	 * @param eventSpec Especificação do evento
	 */
	public void addEvent(EventSpec eventSpec) {
		if (eventSpec != null && eventSpec.getType() != null) {
			events.put(eventSpec.getType(), eventSpec);
		}
	}

	/**
	 * Retorna o nome da chave raiz no write model (formato: "{org}.{project}").
	 * Ex: "yc.ecomigo"
	 *
	 * @return String com a chave raiz
	 */
	public String getRootKey() {
		return orgName + "." + projectName;
	}

	/**
	 * Valida se a especificação do agregado está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		// Validar metadados obrigatórios
		if (orgName == null || orgName.isBlank()) {
			throw new IllegalStateException("AggregateSpecification.orgName não pode ser vazio");
		}
		if (projectName == null || projectName.isBlank()) {
			throw new IllegalStateException("AggregateSpecification.projectName não pode ser vazio");
		}
		if (boundedContextName == null || boundedContextName.isBlank()) {
			throw new IllegalStateException("AggregateSpecification.boundedContextName não pode ser vazio");
		}
		if (aggregateType == null || aggregateType.isBlank()) {
			throw new IllegalStateException("AggregateSpecification.aggregateType não pode ser vazio");
		}

		// Validar que há pelo menos um comando
		if (commands.isEmpty()) {
			throw new IllegalStateException(
					"AggregateSpecification deve ter pelo menos um comando: " + getFullQualifiedName());
		}

		// Validar todos os comandos
		for (CommandSpec cmd : commands.values()) {
			try {
				cmd.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar comando do agregado '" + getFullQualifiedName() + "': " + e.getMessage(),
						e);
			}
		}

		// Validar todos os eventos
		for (EventSpec event : events.values()) {
			try {
				event.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar evento do agregado '" + getFullQualifiedName() + "': " + e.getMessage(), e);
			}
		}

		// Validar read model entity
		if (readModelEntity != null) {
			try {
				readModelEntity.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar entidade do read model do agregado '" + getFullQualifiedName() + "': "
								+ e.getMessage(),
						e);
			}
		}
	}
}
