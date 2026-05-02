package com.yc.robot.core.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Representa um atributo de entidade.
 *
 * Estrutura JSON:
 * {
 *   "nome": {
 *     "name": "nome",
 *     "type": "String",
 *     "sqlType": 12,
 *     "nullable": false,
 *     "unique": false,
 *     "length": 100,
 *     "comment": "Nome completo do cliente",
 *     "default": "",
 *     "_metadata": false
 *   }
 * }
 *
 * IMPORTANTE: Atributos com _metadata: true NÃO devem ser gerados
 * (id, loguser, logversion, logrole são preenchidos automaticamente).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntityAttribute {

	/**
	 * Nome do atributo.
	 */
	private String name;

	/**
	 * Tipo Java: String, Long, Integer, Boolean, Date, Timestamp, Json, Text, Float, Double.
	 */
	private String type;

	/**
	 * Tipo SQL (JDBC constant).
	 * Exemplos:
	 * - 12: VARCHAR (String)
	 * - -5: BIGINT (Long)
	 * - 4: INTEGER (Integer)
	 * - -7: BIT (Boolean)
	 * - 91: DATE (Date)
	 * - 93: TIMESTAMP (Timestamp)
	 * - 1111: OTHER (Json)
	 */
	private Integer sqlType;

	/**
	 * Aceita valor null?
	 */
	private boolean nullable;

	/**
	 * Valor deve ser único no banco de dados?
	 */
	private boolean unique;

	/**
	 * Tamanho máximo (aplicável para String).
	 */
	private Integer length;

	/**
	 * Valor padrão (pode ser String, Number, Boolean).
	 */
	private Object defaultValue;

	/**
	 * Comentário descritivo do atributo.
	 */
	private String comment;

	/**
	 * É atributo de metadado controlado pelo sistema?
	 *
	 * Se true, NÃO deve ser gerado (ex: id, loguser, logversion, logrole).
	 */
	private boolean metadata;

	/**
	 * Verifica se atributo é obrigatório (não aceita null).
	 */
	public boolean isRequired() {
		return !nullable;
	}

	/**
	 * Verifica se atributo deve ser gerado automaticamente.
	 *
	 * Retorna false se:
	 * - É metadado (_metadata: true)
	 * - Tem valor padrão definido (opcional)
	 */
	public boolean shouldGenerate() {
		return !metadata;
	}
}
