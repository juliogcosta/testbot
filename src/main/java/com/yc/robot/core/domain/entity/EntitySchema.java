package com.yc.robot.core.domain.entity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Representa schema completo de entidades carregado do Redis.
 *
 * Estrutura JSON:
 * {
 *   "schema": {
 *     "name": "nome-do-schema",
 *     "entities": {
 *       "cliente": {...},
 *       "prestador": {...},
 *       "servico": {...},
 *       "veiculodecliente": {...}
 *     }
 *   }
 * }
 *
 * Chave Redis: ENGINE:persistence:{APP-NAME}:{tenantId}
 * Exemplo: ENGINE:persistence:SETUP-TO:38d3c643-4e7f-379b-88bd-8e450e40961c
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntitySchema {

	/**
	 * Nome do schema (ex: "assistencia", "vendas").
	 */
	private String schemaName;

	/**
	 * Tenant ID associado ao schema.
	 */
	private String tenantId;

	/**
	 * Mapa de entidades: entityName → EntityDefinition.
	 *
	 * Exemplos de entityName: "cliente", "prestador", "servico".
	 */
	private Map<String, EntityDefinition> entities;

	/**
	 * Timestamp do carregamento.
	 */
	private Instant loadedAt;

	/**
	 * Chave Redis usada no carregamento.
	 */
	private String redisKey;

	/**
	 * Retorna lista de nomes de entidades disponíveis.
	 */
	public List<String> getEntityNames() {
		return entities.keySet().stream()
				.sorted()
				.collect(Collectors.toList());
	}

	/**
	 * Retorna definição de uma entidade específica.
	 *
	 * @param entityName Nome da entidade (ex: "cliente")
	 * @return EntityDefinition ou null se não encontrada
	 */
	public EntityDefinition getEntity(String entityName) {
		return entities.get(entityName);
	}

	/**
	 * Verifica se schema contém entidade com nome especificado.
	 */
	public boolean hasEntity(String entityName) {
		return entities.containsKey(entityName);
	}

	/**
	 * Retorna número total de entidades no schema.
	 */
	public int getEntityCount() {
		return entities.size();
	}

	/**
	 * Retorna número total de atributos em todas as entidades.
	 */
	public int getTotalAttributeCount() {
		return entities.values().stream()
				.mapToInt(e -> e.getAttributes().size())
				.sum();
	}
}
