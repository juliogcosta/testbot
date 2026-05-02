package com.yc.robot.core.domain.spec;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Especificação de um atributo de entidade do read model (projeção).
 *
 * Representa colunas de tabelas PostgreSQL onde os agregados são projetados.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntityAttributeSpec {

	/**
	 * Nome do atributo/coluna (ex: "id", "aggregateid", "status", "cliente")
	 */
	private String name;

	/**
	 * Tipo Java do atributo: Integer, String, Timestamp, Json, Text, Long
	 */
	private String type;

	/**
	 * Tipo SQL (JDBC Type).
	 * Exemplos: 4=INTEGER, 12=VARCHAR, 93=TIMESTAMP, 1111=JSON
	 */
	private int sqlType;

	/**
	 * Permite valor null?
	 */
	private boolean nullable;

	/**
	 * É chave única? (ex: id, aggregateid)
	 */
	private boolean unique;

	/**
	 * Tamanho máximo (apenas para String/VARCHAR)
	 */
	private Integer length;

	/**
	 * Valor padrão do campo (opcional)
	 */
	private Object defaultValue;

	/**
	 * Descrição do atributo (extraída do comment no read model)
	 */
	private String comment;

	/**
	 * Se true, é um atributo de metadata da plataforma (logversion, loguser, logrole).
	 * Esses atributos são gerenciados automaticamente pela plataforma YCodify.
	 */
	private boolean metadata;

	/**
	 * Verifica se o atributo é do tipo Timestamp.
	 *
	 * @return true se type == "Timestamp"
	 */
	public boolean isTimestamp() {
		return "Timestamp".equals(type);
	}

	/**
	 * Verifica se o atributo é do tipo Json.
	 *
	 * @return true se type == "Json"
	 */
	public boolean isJson() {
		return "Json".equals(type);
	}

	/**
	 * Verifica se o atributo é chave primária.
	 * Considera "id" ou "aggregateid" como chaves primárias.
	 *
	 * @return true se name == "id" ou "aggregateid"
	 */
	public boolean isPrimaryKey() {
		return "id".equals(name) || "aggregateid".equals(name);
	}

	/**
	 * Converte sqlType (int) para descrição legível.
	 *
	 * @return String com o nome do tipo SQL (ex: "INTEGER", "VARCHAR", "TIMESTAMP")
	 */
	public String getSqlTypeName() {
		switch (sqlType) {
			case 4:
				return "INTEGER";
			case 12:
				return "VARCHAR";
			case 93:
				return "TIMESTAMP";
			case 1111:
				return "JSON";
			case -1:
				return "LONGVARCHAR/TEXT";
			case -5:
				return "BIGINT";
			default:
				return "UNKNOWN(" + sqlType + ")";
		}
	}

	/**
	 * Valida se a especificação do atributo está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		if (name == null || name.isBlank()) {
			throw new IllegalStateException("EntityAttributeSpec.name não pode ser vazio");
		}
		if (type == null || type.isBlank()) {
			throw new IllegalStateException("EntityAttributeSpec.type não pode ser vazio para atributo: " + name);
		}
	}
}
