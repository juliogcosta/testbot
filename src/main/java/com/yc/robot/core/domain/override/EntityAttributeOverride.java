package com.yc.robot.core.domain.override;

import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Representa um ajuste/override de valor de atributo de entidade.
 *
 * Permite substituir valores gerados automaticamente por valores customizados.
 *
 * Exemplo:
 * - tenantId: "3b185104-c2ac-30ac-ba93-3a0678900815"
 * - entityName: "cliente"
 * - attributePath: "whatsapp" (ou "endereco.logradouro" para atributos aninhados)
 * - overrideValue: {"ddd": "11", "numero": "999999999", "tipo": "CELULAR"}
 *
 * Quando DataGenerator for gerar dados para "cliente.whatsapp",
 * ao invés de gerar {"seed": ..., "virtualId": 1, "type": "generated"},
 * usará {"ddd": "11", "numero": "999999999", "tipo": "CELULAR"}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EntityAttributeOverride {

	/**
	 * Tenant ID (escopo do override).
	 */
	private String tenantId;

	/**
	 * Nome da entidade (ex: "cliente", "prestador").
	 */
	private String entityName;

	/**
	 * Caminho do atributo (ex: "whatsapp", "endereco", "endereco.logradouro").
	 * Suporta paths aninhados usando dot notation.
	 */
	private String attributePath;

	/**
	 * Valor customizado para substituir geração automática.
	 * Pode ser:
	 * - Map (para objetos compostos)
	 * - String, Long, Integer, Boolean (para valores primitivos)
	 * - List (para arrays)
	 */
	private Object overrideValue;

	/**
	 * Descrição/comentário do ajuste (opcional).
	 */
	private String description;

	/**
	 * Retorna chave única para identificar o override.
	 * Formato: {tenantId}:{entityName}:{attributePath}
	 */
	public String getKey() {
		return String.format("%s:%s:%s", tenantId, entityName, attributePath);
	}

	/**
	 * Cria override a partir de chave + valor.
	 */
	public static EntityAttributeOverride fromKey(String key, Object overrideValue) {
		String[] parts = key.split(":", 3);
		if (parts.length != 3) {
			throw new IllegalArgumentException("Key inválida. Formato esperado: tenantId:entityName:attributePath");
		}

		return EntityAttributeOverride.builder()
				.tenantId(parts[0])
				.entityName(parts[1])
				.attributePath(parts[2])
				.overrideValue(overrideValue)
				.build();
	}
}
