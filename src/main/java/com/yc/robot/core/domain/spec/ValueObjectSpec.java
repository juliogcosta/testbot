package com.yc.robot.core.domain.spec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Especificação de um valueObject (objeto ou array de objetos).
 *
 * ValueObjects representam estruturas complexas aninhadas em comandos CQRS,
 * como "cliente", "endereço", "items", etc.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ValueObjectSpec {

	/**
	 * Nome do valueObject (ex: "cliente", "items", "endereco")
	 */
	private String name;

	/**
	 * Se true, é um array de objetos (valueObject.multiple).
	 * Se false, é um objeto único (valueObject.single).
	 */
	private boolean multiple;

	/**
	 * Atributos do valueObject (Map: nome do atributo → especificação)
	 */
	@Builder.Default
	private Map<String, AttributeSpec> attributes = new HashMap<>();

	/**
	 * Gera um payload de exemplo (objeto JSON) baseado nos atributos.
	 *
	 * @return Map representando o valueObject com valores de exemplo
	 */
	public Map<String, Object> generateSamplePayload() {
		Map<String, Object> payload = new LinkedHashMap<>();
		for (AttributeSpec attr : attributes.values()) {
			payload.put(attr.getName(), attr.generateSampleValue());
		}
		return payload;
	}

	/**
	 * Retorna lista com nomes de todos os atributos do valueObject.
	 *
	 * @return Lista de nomes (ex: ["id", "nome", "docfiscal"])
	 */
	public List<String> getAttributeNames() {
		return new ArrayList<>(attributes.keySet());
	}

	/**
	 * Adiciona um atributo ao valueObject.
	 *
	 * @param attrSpec Especificação do atributo a adicionar
	 */
	public void addAttribute(AttributeSpec attrSpec) {
		if (attrSpec != null && attrSpec.getName() != null) {
			attributes.put(attrSpec.getName(), attrSpec);
		}
	}

	/**
	 * Valida se a especificação do valueObject está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		if (name == null || name.isBlank()) {
			throw new IllegalStateException("ValueObjectSpec.name não pode ser vazio");
		}
		if (attributes.isEmpty()) {
			throw new IllegalStateException("ValueObjectSpec.attributes não pode estar vazio para: " + name);
		}
		// Validar cada atributo
		for (AttributeSpec attr : attributes.values()) {
			try {
				attr.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar atributo de valueObject '" + name + "': " + e.getMessage(), e);
			}
		}
	}
}
