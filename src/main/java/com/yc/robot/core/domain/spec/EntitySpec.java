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
 * Especificação de uma entidade do read model (projeção).
 *
 * Representa a estrutura de uma tabela PostgreSQL onde os agregados são projetados
 * após a execução de comandos CQRS.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntitySpec {

	/**
	 * Nome da entidade/tabela (ex: "atendimento", "cliente", "pedido")
	 */
	private String name;

	/**
	 * Tipo de banco de dados: "sql", "nosql"
	 */
	private String dbType;

	/**
	 * Descrição da entidade (extraída do comment no read model)
	 */
	private String comment;

	/**
	 * Roles (perfis) com permissão de leitura.
	 * Ex: ["MASTER", "ATENDENTE", "GERENTE"]
	 */
	@Builder.Default
	private List<String> readRoles = new ArrayList<>();

	/**
	 * Roles (perfis) com permissão de escrita.
	 * Ex: ["MASTER", "ATENDENTE", "GERENTE"]
	 */
	@Builder.Default
	private List<String> writeRoles = new ArrayList<>();

	/**
	 * Atributos/colunas da entidade (Map: nome do atributo → especificação)
	 */
	@Builder.Default
	private Map<String, EntityAttributeSpec> attributes = new HashMap<>();

	/**
	 * Retorna lista de nomes de atributos que são chaves únicas.
	 *
	 * @return Lista de nomes (ex: ["id", "aggregateid"])
	 */
	public List<String> getUniqueKeys() {
		return attributes.values().stream()
				.filter(EntityAttributeSpec::isUnique)
				.map(EntityAttributeSpec::getName)
				.collect(Collectors.toList());
	}

	/**
	 * Retorna especificação de um atributo pelo nome.
	 *
	 * @param name Nome do atributo
	 * @return EntityAttributeSpec ou null se não encontrado
	 */
	public EntityAttributeSpec getAttribute(String name) {
		return attributes.get(name);
	}

	/**
	 * Verifica se a entidade possui um atributo com o nome especificado.
	 *
	 * @param name Nome do atributo
	 * @return true se o atributo existe
	 */
	public boolean hasAttribute(String name) {
		return attributes.containsKey(name);
	}

	/**
	 * Retorna lista de nomes de todos os atributos da entidade.
	 *
	 * @return Lista de nomes (ex: ["id", "aggregateid", "status", "cliente", "solicitadoem"])
	 */
	public List<String> getAttributeNames() {
		return new ArrayList<>(attributes.keySet());
	}

	/**
	 * Retorna lista de atributos de metadata (logversion, loguser, logrole).
	 *
	 * @return Lista de EntityAttributeSpec que são metadata
	 */
	public List<EntityAttributeSpec> getMetadataAttributes() {
		return attributes.values().stream()
				.filter(EntityAttributeSpec::isMetadata)
				.collect(Collectors.toList());
	}

	/**
	 * Retorna lista de atributos que são Timestamps (terminam com "em").
	 * Ex: "solicitadoem", "ajustadoem", "confirmadoem"
	 *
	 * @return Lista de EntityAttributeSpec do tipo Timestamp
	 */
	public List<EntityAttributeSpec> getTimestampAttributes() {
		return attributes.values().stream()
				.filter(EntityAttributeSpec::isTimestamp)
				.collect(Collectors.toList());
	}

	/**
	 * Retorna lista de atributos que são JSON.
	 * Ex: "cliente", "veiculo", "items"
	 *
	 * @return Lista de EntityAttributeSpec do tipo Json
	 */
	public List<EntityAttributeSpec> getJsonAttributes() {
		return attributes.values().stream()
				.filter(EntityAttributeSpec::isJson)
				.collect(Collectors.toList());
	}

	/**
	 * Adiciona um atributo à entidade.
	 *
	 * @param attrSpec Especificação do atributo
	 */
	public void addAttribute(EntityAttributeSpec attrSpec) {
		if (attrSpec != null && attrSpec.getName() != null) {
			attributes.put(attrSpec.getName(), attrSpec);
		}
	}

	/**
	 * Valida se a especificação da entidade está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		if (name == null || name.isBlank()) {
			throw new IllegalStateException("EntitySpec.name não pode ser vazio");
		}
		if (dbType == null || dbType.isBlank()) {
			throw new IllegalStateException("EntitySpec.dbType não pode ser vazio para entidade: " + name);
		}

		// Validar que existe atributo "aggregateid" (chave que liga write/read model)
		if (!hasAttribute("aggregateid")) {
			throw new IllegalStateException(
					"EntitySpec deve ter atributo 'aggregateid' (UUID do agregado): " + name);
		}

		// Validar que aggregateid é unique
		EntityAttributeSpec aggregateid = getAttribute("aggregateid");
		if (!aggregateid.isUnique()) {
			throw new IllegalStateException(
					"EntitySpec.aggregateid deve ser unique para entidade: " + name);
		}

		// Validar que existe atributo "status"
		if (!hasAttribute("status")) {
			throw new IllegalStateException("EntitySpec deve ter atributo 'status': " + name);
		}

		// Validar cada atributo
		for (EntityAttributeSpec attr : attributes.values()) {
			try {
				attr.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar atributo da entidade '" + name + "': " + e.getMessage(), e);
			}
		}
	}
}
