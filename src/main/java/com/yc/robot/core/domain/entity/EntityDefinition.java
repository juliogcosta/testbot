package com.yc.robot.core.domain.entity;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Representa uma entidade SQL (ex: "cliente", "prestador", "servico").
 *
 * Estrutura JSON:
 * {
 *   "cliente": {
 *     "name": "cliente",
 *     "attributes": {
 *       "id": {...},
 *       "nome": {...},
 *       "status": {...},
 *       ...
 *     },
 *     "associations": {...},
 *     "components": {...},
 *     "_conf": {
 *       "type": "entity",
 *       "dbType": "sql",
 *       "accessControl": {...},
 *       "concurrencyControl": true,
 *       "comment": "..."
 *     }
 *   }
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntityDefinition {

	/**
	 * Nome da entidade (ex: "cliente", "prestador").
	 */
	private String name;

	/**
	 * Mapa de atributos: attributeName → EntityAttribute.
	 */
	private Map<String, EntityAttribute> attributes;

	/**
	 * Associações (relacionamentos com outras entidades).
	 * Estrutura livre (Map genérico).
	 */
	private Map<String, Object> associations;

	/**
	 * Componentes (value objects embutidos).
	 * Estrutura livre (Map genérico).
	 */
	private Map<String, Object> components;

	/**
	 * Configuração da entidade (_conf).
	 */
	private EntityConfig config;

	/**
	 * Retorna lista de atributos obrigatórios (nullable: false).
	 *
	 * Exclui atributos de metadados (_metadata: true).
	 */
	public List<EntityAttribute> getRequiredAttributes() {
		return attributes.values().stream()
				.filter(attr -> attr.isRequired() && !attr.isMetadata())
				.collect(Collectors.toList());
	}

	/**
	 * Retorna lista de atributos opcionais (nullable: true).
	 *
	 * Exclui atributos de metadados (_metadata: true).
	 */
	public List<EntityAttribute> getOptionalAttributes() {
		return attributes.values().stream()
				.filter(attr -> !attr.isRequired() && !attr.isMetadata())
				.collect(Collectors.toList());
	}

	/**
	 * Retorna lista de atributos únicos (unique: true).
	 */
	public List<EntityAttribute> getUniqueAttributes() {
		return attributes.values().stream()
				.filter(EntityAttribute::isUnique)
				.collect(Collectors.toList());
	}

	/**
	 * Retorna lista de atributos que devem ser gerados.
	 *
	 * Filtra atributos com _metadata: true (id, loguser, logversion, logrole).
	 */
	public List<EntityAttribute> getGeneratableAttributes() {
		return attributes.values().stream()
				.filter(EntityAttribute::shouldGenerate)
				.collect(Collectors.toList());
	}

	/**
	 * Retorna atributo por nome.
	 */
	public EntityAttribute getAttribute(String attributeName) {
		return attributes.get(attributeName);
	}

	/**
	 * Verifica se entidade tem atributo com nome especificado.
	 */
	public boolean hasAttribute(String attributeName) {
		return attributes.containsKey(attributeName);
	}

	/**
	 * Retorna tipo de banco de dados (sql ou nosql).
	 */
	public String getDbType() {
		return config != null ? config.getDbType() : "sql";
	}

	/**
	 * Verifica se entidade usa controle de concorrência (logversion).
	 */
	public boolean hasConcurrencyControl() {
		return config != null && config.isConcurrencyControl();
	}
}
