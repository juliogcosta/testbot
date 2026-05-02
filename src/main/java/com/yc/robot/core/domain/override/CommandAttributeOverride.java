package com.yc.robot.core.domain.override;

import java.time.Instant;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Override de atributos para comandos CQRS.
 *
 * Permite customizar valores de atributos e valueObjects durante
 * geração automática de payloads de comandos.
 *
 * Hierarquia de identificação:
 * - {orgName}.{projectName} (ex: "yc.ecomigo")
 * - {boundedContext}.{aggregateName} (ex: "assistencia.atendimento")
 * - {commandName} (ex: "solicitar")
 *
 * Formato dos overrides:
 * {
 *   "tipodeocorrencia": "Pneu furado",              // attribute simples
 *   "cliente": {                                     // valueObject.single
 *     "docfiscal": {
 *       "tipo": "CPF",
 *       "doc": "12345678901"
 *     }
 *   },
 *   "base": {                                        // valueObject.single completo
 *     "tipo": "COMERCIAL",
 *     "logradouro": "Av. Paulista",
 *     ...
 *   }
 * }
 *
 * IMPORTANTE: Os overrides podem ser parciais (ex: apenas cliente.docfiscal)
 * ou completos (ex: cliente inteiro).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommandAttributeOverride {

	/**
	 * Tenant ID (UUID) para execução do comando no persistence-crs.
	 */
	private String tenantId;

	/**
	 * Tenant ID (UUID) para queries no persistence-q.
	 * Se null, usa o mesmo valor de tenantId.
	 */
	private String queryTenantId;

	/**
	 * Nome da organização (ex: "yc").
	 */
	private String orgName;

	/**
	 * Nome do projeto (ex: "ecomigo").
	 */
	private String projectName;

	/**
	 * Nome do bounded context (ex: "assistencia").
	 */
	private String boundedContext;

	/**
	 * Nome do agregado (ex: "atendimento").
	 */
	private String aggregateName;

	/**
	 * Nome do comando (ex: "solicitar").
	 */
	private String commandName;

	/**
	 * Mapa de overrides.
	 *
	 * Chaves podem ser:
	 * - Atributos simples: "tipodeocorrencia"
	 * - ValueObjects aninhados: "cliente.docfiscal"
	 * - ValueObjects completos: "cliente" (com todos os atributos)
	 *
	 * Valores podem ser:
	 * - Primitivos (String, Long, Integer, Boolean)
	 * - Maps (para valueObjects)
	 * - Lists (para valueObjects multiple)
	 */
	private Map<String, Object> overrides;

	/**
	 * Descrição opcional do override (para documentação).
	 */
	private String description;

	/**
	 * Timestamp de criação do override.
	 */
	@Builder.Default
	private Instant createdAt = Instant.now();

	/**
	 * Timestamp da última atualização do override.
	 */
	@Builder.Default
	private Instant updatedAt = Instant.now();

	/**
	 * Retorna chave única para identificar o override.
	 *
	 * Formato: {tenantId}:{orgName}.{projectName}:{boundedContext}.{aggregateName}:{commandName}
	 *
	 * @return Chave única
	 */
	public String getKey() {
		return String.format("%s:%s.%s:%s.%s:%s",
				tenantId,
				orgName,
				projectName,
				boundedContext,
				aggregateName,
				commandName);
	}

	/**
	 * Retorna identificador do agregado (org.project:boundedContext.aggregate).
	 *
	 * @return Identificador do agregado
	 */
	public String getAggregateId() {
		return String.format("%s.%s:%s.%s",
				orgName,
				projectName,
				boundedContext,
				aggregateName);
	}

	/**
	 * Verifica se override contém valor para um atributo específico.
	 *
	 * Suporta paths aninhados (ex: "cliente.docfiscal").
	 *
	 * @param attributePath Path do atributo (ex: "tipodeocorrencia" ou "cliente.docfiscal")
	 * @return true se override contém valor para o atributo
	 */
	public boolean hasOverride(String attributePath) {
		if (overrides == null || overrides.isEmpty()) {
			return false;
		}

		// Path simples (ex: "tipodeocorrencia")
		if (!attributePath.contains(".")) {
			return overrides.containsKey(attributePath);
		}

		// Path aninhado (ex: "cliente.docfiscal")
		String[] parts = attributePath.split("\\.");
		Map<String, Object> current = overrides;

		for (int i = 0; i < parts.length - 1; i++) {
			Object value = current.get(parts[i]);
			if (!(value instanceof Map)) {
				return false;
			}
			current = (Map<String, Object>) value;
		}

		return current.containsKey(parts[parts.length - 1]);
	}

	/**
	 * Retorna valor do override para um atributo específico.
	 *
	 * Suporta paths aninhados (ex: "cliente.docfiscal").
	 *
	 * @param attributePath Path do atributo
	 * @return Valor do override ou null se não existe
	 */
	public Object getOverrideValue(String attributePath) {
		if (overrides == null || overrides.isEmpty()) {
			return null;
		}

		// Path simples (ex: "tipodeocorrencia")
		if (!attributePath.contains(".")) {
			return overrides.get(attributePath);
		}

		// Path aninhado (ex: "cliente.docfiscal")
		String[] parts = attributePath.split("\\.");
		Map<String, Object> current = overrides;

		for (int i = 0; i < parts.length - 1; i++) {
			Object value = current.get(parts[i]);
			if (!(value instanceof Map)) {
				return null;
			}
			current = (Map<String, Object>) value;
		}

		return current.get(parts[parts.length - 1]);
	}

	/**
	 * Atualiza timestamp de modificação.
	 */
	public void touch() {
		this.updatedAt = Instant.now();
	}

	/**
	 * Retorna o tenant ID para queries no persistence-q.
	 * Se queryTenantId não foi especificado, retorna tenantId.
	 *
	 * @return Tenant ID para queries
	 */
	public String getEffectiveQueryTenantId() {
		return queryTenantId != null ? queryTenantId : tenantId;
	}
}
