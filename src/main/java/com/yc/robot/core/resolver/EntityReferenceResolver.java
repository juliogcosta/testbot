package com.yc.robot.core.resolver;

import java.util.List;
import java.util.Map;
import java.util.Random;

import org.springframework.stereotype.Component;

import com.yc.robot.adapter.outbound.projection.ProjectionClient;
import com.yc.robot.adapter.outbound.projection.ProjectionClientFactory;
import com.yc.robot.core.domain.client.ProjectionState;
import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.domain.spec.ValueObjectSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Resolve referências a entidades existentes no banco.
 *
 * ValueObjects com atributo "id" (Long/Integer) são considerados referências a entidades.
 *
 * Estratégias de resolução (em ordem de prioridade):
 * 1. Referência manual (fornecida pelo usuário)
 * 2. Pool pré-configurado (entity-references.json)
 * 3. Auto-query (consulta primeira entidade disponível no persistence-q)
 * 4. Falha com mensagem clara
 *
 * IMPORTANTE: Não há código específico de domínio - funciona com qualquer entidade.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EntityReferenceResolver {

	private final EntityReferenceConfig referenceConfig;
	private final ProjectionClientFactory projectionClientFactory;
	private final Random random = new Random();

	/**
	 * Detecta se um valueObject é uma referência a entidade.
	 *
	 * Heurística: se tem atributo "id" do tipo Long ou Integer como primeiro atributo.
	 *
	 * @param voSpec Especificação do valueObject
	 * @return true se é referência
	 */
	public boolean isEntityReference(ValueObjectSpec voSpec) {
		if (voSpec == null || voSpec.getAttributes() == null || voSpec.getAttributes().isEmpty()) {
			return false;
		}

		// Verificar se primeiro atributo é "id" do tipo Long ou Integer
		List<String> attrNames = voSpec.getAttributeNames();
		if (attrNames.isEmpty()) {
			return false;
		}

		String firstAttrName = attrNames.get(0);
		if (!"id".equals(firstAttrName)) {
			return false;
		}

		AttributeSpec idAttr = voSpec.getAttributes().get("id");
		if (idAttr == null) {
			return false;
		}

		String type = idAttr.getType();
		boolean isReference = "Long".equals(type) || "Integer".equals(type);

		log.debug("isEntityReference('{}') = {} (primeiro atributo: {}, tipo: {})",
				voSpec.getName(), isReference, firstAttrName, type);

		return isReference;
	}

	/**
	 * Resolve referência a uma entidade.
	 *
	 * @param entityName Nome da entidade (ex: "cliente", "prestador")
	 * @param voSpec Especificação do valueObject
	 * @param context Contexto de geração
	 * @return Dados completos da entidade
	 * @throws IllegalStateException se não foi possível resolver
	 */
	public Map<String, Object> resolveEntityReference(
			String entityName,
			ValueObjectSpec voSpec,
			GenerationContext context) {

		log.info("Resolvendo referência: entity={}, valueObject={}", entityName, voSpec.getName());

		// 1. Verificar se usuário forneceu referência manual
		if (context.hasReference(voSpec.getName())) {
			Map<String, Object> providedRef = context.getReference(voSpec.getName());

			log.info("Referência manual fornecida para '{}': {}", voSpec.getName(), providedRef);

			// Se forneceu apenas id, buscar dados completos
			if (providedRef.containsKey("id") && providedRef.size() == 1) {
				Object idObj = providedRef.get("id");
				Long id = convertToLong(idObj);

				log.info("Buscando dados completos para '{}' (id={})", entityName, id);
				return fetchEntityById(entityName, id, context.getTenantId());
			}

			// Usuário forneceu dados completos
			return providedRef;
		}

		// 2. Usuário NÃO forneceu → consultar entidade disponível automaticamente
		log.info("Referência não fornecida para '{}'. Buscando entidade disponível automaticamente...",
				voSpec.getName());

		return findAvailableEntity(entityName, voSpec.getName(), context);
	}

	/**
	 * Busca entidade por ID no persistence-q.
	 *
	 * @param entityName Nome da entidade
	 * @param id ID da entidade
	 * @param tenantId Tenant ID
	 * @return Dados da entidade
	 * @throws IllegalStateException se não encontrada
	 */
	private Map<String, Object> fetchEntityById(String entityName, Long id, String tenantId) {
		try {
			ProjectionClient projectionClient = projectionClientFactory.getClient(entityName);
			ProjectionState state = projectionClient.queryById(entityName, id, tenantId);
			return state.getRawData();
		} catch (IllegalStateException e) {
			log.error("Entidade não encontrada: {}(id={})", entityName, id);
			throw new IllegalStateException(
					"Referência inválida: entidade '" + entityName + "' com id=" + id + " não encontrada no banco");
		}
	}

	/**
	 * Busca uma entidade disponível automaticamente.
	 *
	 * Estratégias (em ordem de prioridade):
	 * A. Usar pool pré-configurado (./data/entity-references.json)
	 * B. Consultar primeira entidade disponível no persistence-q
	 * C. Falhar com mensagem clara
	 *
	 * @param entityName Nome da entidade
	 * @param voName Nome do valueObject
	 * @param context Contexto de geração
	 * @return Dados da entidade
	 * @throws IllegalStateException se não foi possível resolver
	 */
	private Map<String, Object> findAvailableEntity(String entityName, String voName, GenerationContext context) {
		String aggregateFQN = context.getAggregateFullyQualifiedName();

		// A. Verificar se há pool pré-configurado
		List<Long> availableIds = referenceConfig.getAvailableIds(aggregateFQN, entityName);

		if (availableIds != null && !availableIds.isEmpty()) {
			Long selectedId = selectIdFromPool(availableIds, context);
			log.info("Usando id do pool para '{}': {} (pool size: {})",
					entityName, selectedId, availableIds.size());

			return fetchEntityById(entityName, selectedId, context.getTenantId());
		}

		// B. Consultar primeira entidade disponível no persistence-q
		log.info("Pool não configurado para '{}'. Consultando primeira entidade disponível...", entityName);

		ProjectionClient projectionClient = projectionClientFactory.getClient(entityName);
		List<ProjectionState> states = projectionClient.queryAll(
				entityName,
				context.getTenantId(),
				1 // limit: apenas 1 resultado
		);

		if (!states.isEmpty()) {
			Map<String, Object> entity = states.get(0).getRawData();
			log.info("Entidade '{}' encontrada automaticamente: id={}",
					entityName, entity.get("id"));
			return entity;
		}

		// C. Falhar com mensagem clara
		throw new IllegalStateException(buildFailureMessage(entityName, voName, aggregateFQN));
	}

	/**
	 * Seleciona ID aleatório do pool.
	 *
	 * Se deterministicMode=true, usa seed para seleção determinística.
	 * Se deterministicMode=false, usa aleatoriedade.
	 *
	 * @param availableIds Lista de IDs disponíveis
	 * @param context Contexto de geração
	 * @return ID selecionado
	 */
	private Long selectIdFromPool(List<Long> availableIds, GenerationContext context) {
		if (availableIds.size() == 1) {
			return availableIds.get(0);
		}

		int index;
		if (context.isDeterministicMode()) {
			// Modo determinístico: usa seed para gerar índice
			long seed = context.getSeed();
			index = (int) ((seed + context.getVirtualId()) % availableIds.size());
		} else {
			// Modo aleatório
			index = random.nextInt(availableIds.size());
		}

		return availableIds.get(index);
	}

	/**
	 * Converte Object para Long (suporta Integer, Long, String).
	 */
	private Long convertToLong(Object idObj) {
		if (idObj instanceof Long) {
			return (Long) idObj;
		} else if (idObj instanceof Integer) {
			return ((Integer) idObj).longValue();
		} else if (idObj instanceof String) {
			try {
				return Long.parseLong((String) idObj);
			} catch (NumberFormatException e) {
				throw new IllegalStateException("ID inválido: '" + idObj + "' não é um número");
			}
		} else {
			throw new IllegalStateException("ID inválido: tipo não suportado (" + idObj.getClass() + ")");
		}
	}

	/**
	 * Constrói mensagem de erro detalhada quando não é possível resolver referência.
	 */
	private String buildFailureMessage(String entityName, String voName, String aggregateFQN) {
		return String.format(
				"Não foi possível resolver referência para '%s'. Opções:%n"
						+ "1) Forneça 'references': {'%s': {'id': <id>}}%n"
						+ "2) Configure pool em ./data/entity-references.json:%n"
						+ "   {\"%s\": {\"%s\": [1, 2, 3]}}%n"
						+ "3) Garanta que existe ao menos 1 registro de '%s' no banco",
				voName, voName, aggregateFQN, entityName, entityName);
	}
}
