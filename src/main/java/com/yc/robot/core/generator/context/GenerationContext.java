package com.yc.robot.core.generator.context;

import java.util.HashMap;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Contexto compartilhado durante geração de payload de comando.
 *
 * Contém:
 * - virtualId: ID virtual do agregado (1, 2, 3...)
 * - seed: Seed para geração determinística
 * - commandName: Nome do comando sendo executado
 * - tenantId: Tenant ID (para queries no persistence-q)
 * - userProvidedData: Dados manuais fornecidos pelo usuário
 * - references: Referências a entidades externas (ex: {"cliente": {"id": 5}})
 *
 * Thread-safe: Imutável após criação (via Lombok @Builder)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GenerationContext {

	/**
	 * ID virtual do agregado (1, 2, 3...).
	 * Usado para geração determinística de dados.
	 */
	private int virtualId;

	/**
	 * Seed para geração determinística.
	 * Se não especificado, usa System.currentTimeMillis().
	 */
	@Builder.Default
	private long seed = System.currentTimeMillis();

	/**
	 * Nome do comando sendo executado (ex: "solicitar", "ajustar").
	 */
	private String commandName;

	/**
	 * Tenant ID (necessário para queries no persistence-q).
	 */
	private String tenantId;

	/**
	 * Nome completo do agregado (ex: "assistencia.atendimento").
	 * Usado para resolver referências no entity-references.json.
	 */
	private String aggregateFullyQualifiedName;

	/**
	 * Nome da organização (ex: "yc").
	 * Usado para buscar overrides de comandos.
	 */
	private String orgName;

	/**
	 * Nome do projeto (ex: "ecomigo").
	 * Usado para buscar overrides de comandos.
	 */
	private String projectName;

	/**
	 * Nome do bounded context (ex: "assistencia").
	 * Usado para buscar overrides de comandos.
	 */
	private String boundedContext;

	/**
	 * Nome do agregado (ex: "atendimento").
	 * Usado para buscar overrides de comandos.
	 */
	private String aggregateName;

	/**
	 * Estado atual do agregado (para comandos de transição).
	 * Contém dados completos do agregado retornados pelo persistence-crs.
	 * Usado para reutilizar valores existentes ao gerar payload de comandos subsequentes.
	 * Null para comandos de criação.
	 */
	private Map<String, Object> currentAggregateState;

	/**
	 * Dados manuais fornecidos pelo usuário (modo híbrido).
	 * Se fornecido, esses dados têm prioridade sobre geração automática.
	 */
	@Builder.Default
	private Map<String, Object> userProvidedData = new HashMap<>();

	/**
	 * Referências a entidades externas.
	 * Formato: {<entityName>: {<entityData>}}
	 * Exemplos:
	 * - {"cliente": {"id": 5}}
	 * - {"prestador": {"id": 20, "nome": "Prestador XYZ"}}
	 */
	@Builder.Default
	private Map<String, Map<String, Object>> references = new HashMap<>();

	/**
	 * Modo estrito: se true, falha em inconsistências.
	 * Se false, tenta continuar com valores padrão.
	 */
	@Builder.Default
	private boolean strictMode = true;

	/**
	 * Modo determinístico: se true, mesma seed gera mesmos dados.
	 * Se false, usa aleatoriedade.
	 */
	@Builder.Default
	private boolean deterministicMode = true;

	// ==================== Métodos Auxiliares ====================

	/**
	 * Verifica se existe referência manual fornecida para uma entidade.
	 *
	 * @param entityName Nome da entidade (ex: "cliente", "prestador")
	 * @return true se referência existe
	 */
	public boolean hasReference(String entityName) {
		return references != null && references.containsKey(entityName);
	}

	/**
	 * Retorna referência manual para uma entidade.
	 *
	 * @param entityName Nome da entidade
	 * @return Mapa com dados da referência (ou null se não existe)
	 */
	public Map<String, Object> getReference(String entityName) {
		return references != null ? references.get(entityName) : null;
	}

	/**
	 * Adiciona referência manual para uma entidade.
	 *
	 * @param entityName Nome da entidade
	 * @param entityData Dados da entidade
	 */
	public void addReference(String entityName, Map<String, Object> entityData) {
		if (references == null) {
			references = new HashMap<>();
		}
		references.put(entityName, entityData);
	}

	/**
	 * Verifica se usuário forneceu dados manuais.
	 *
	 * @return true se existem dados manuais
	 */
	public boolean hasUserProvidedData() {
		return userProvidedData != null && !userProvidedData.isEmpty();
	}

	/**
	 * Retorna dado manual fornecido pelo usuário.
	 *
	 * @param key Nome do campo
	 * @return Valor fornecido (ou null se não existe)
	 */
	public Object getUserProvidedValue(String key) {
		return userProvidedData != null ? userProvidedData.get(key) : null;
	}
}
