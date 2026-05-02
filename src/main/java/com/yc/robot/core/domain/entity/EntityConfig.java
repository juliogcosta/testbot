package com.yc.robot.core.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Representa configuração de uma entidade (_conf).
 *
 * Estrutura JSON:
 * {
 *   "_conf": {
 *     "type": "entity",
 *     "dbType": "sql",
 *     "concurrencyControl": true,
 *     "comment": "Cadastro de clientes",
 *     "accessControl": {
 *       "read": [...],
 *       "write": [...]
 *     }
 *   }
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntityConfig {

	/**
	 * Tipo de definição (geralmente "entity").
	 */
	private String type;

	/**
	 * Tipo de banco de dados: "sql" ou "nosql".
	 */
	private String dbType;

	/**
	 * Usa controle de concorrência otimista? (logversion).
	 */
	private boolean concurrencyControl;

	/**
	 * Comentário descritivo da entidade.
	 */
	private String comment;

	/**
	 * Controle de acesso (roles com permissão read/write).
	 */
	private AccessControl accessControl;

	/**
	 * Estratégia de super entidade (se aplicável).
	 */
	private String superEntityStrategy;

	/**
	 * Super entidade (se aplicável).
	 */
	private String superEntity;
}
