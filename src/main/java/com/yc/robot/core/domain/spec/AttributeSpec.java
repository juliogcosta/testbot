package com.yc.robot.core.domain.spec;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Especificação de um atributo simples (não valueObject).
 *
 * Representa atributos básicos de comandos CQRS, como String, Long, Integer, etc.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttributeSpec {

	/**
	 * Nome do atributo (ex: "tipodeocorrencia", "descricao")
	 */
	private String name;

	/**
	 * Tipo do atributo: String, Long, Integer, Json, Timestamp, Text
	 */
	private String type;

	/**
	 * Tamanho máximo (apenas para tipo String)
	 */
	private Integer length;

	/**
	 * Permite valor null?
	 */
	private boolean nullable;

	/**
	 * Descrição do atributo (extraída do comment no write model)
	 */
	private String comment;

	/**
	 * Verifica se o atributo requer especificação de tamanho (apenas String).
	 *
	 * @return true se type == "String"
	 */
	public boolean requiresLength() {
		return "String".equals(type);
	}

	/**
	 * Gera um valor de exemplo baseado no tipo do atributo.
	 *
	 * @return Objeto com valor de exemplo (String, Long, Integer, etc.)
	 */
	public Object generateSampleValue() {
		if (type == null) {
			return null;
		}

		switch (type) {
			case "String":
				return "exemplo_" + name;
			case "Long":
				return 1L;
			case "Integer":
				return 1;
			case "Json":
				return "{}";
			case "Timestamp":
				return "2026-02-25T12:00:00Z";
			case "Text":
				return "Texto de exemplo para " + name;
			default:
				return null;
		}
	}

	/**
	 * Valida se a especificação do atributo está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		if (name == null || name.isBlank()) {
			throw new IllegalStateException("AttributeSpec.name não pode ser vazio");
		}
		if (type == null || type.isBlank()) {
			throw new IllegalStateException("AttributeSpec.type não pode ser vazio para atributo: " + name);
		}
		if (requiresLength() && (length == null || length <= 0)) {
			throw new IllegalStateException(
					"AttributeSpec.length deve ser especificado e positivo para String: " + name);
		}
	}
}
