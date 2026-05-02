package com.yc.robot.core.resolver;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.adapter.outbound.ecom.EcomSuporteClient;
import com.yc.robot.adapter.outbound.projection.ProjectionClient;
import com.yc.robot.adapter.outbound.projection.ProjectionClientFactory;
import com.yc.robot.core.domain.client.ProjectionState;
import com.yc.robot.core.domain.override.CommandAttributeOverride;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Resolve referências dinâmicas em command overrides, buscando dados reais do persistence-q.
 *
 * Funcionalidades:
 * - Detecta overrides que são referências a entidades (têm apenas "id" ou são objetos vazios)
 * - Busca entidades do persistence-q
 * - Suporta _entityName customizado para mapear nomes diferentes
 * - Escolhe aleatoriamente se múltiplos resultados (top 3)
 * - Filtra metadata (loguser, logversion, logrole)
 *
 * Exemplos:
 * - {"cliente": {"id": 2}} → busca cliente id=2
 * - {"prestador": {}} → busca 3 prestadores, escolhe 1 aleatoriamente
 * - {"servico": {"id": 5, "_entityName": "servico_assistencia"}} → busca servico_assistencia id=5
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommandOverrideResolver {

	private final ProjectionClientFactory projectionClientFactory;
	private final EcomSuporteClient ecomSuporteClient;
	private final AuthService authService;
	private final ObjectMapper objectMapper;
	private final Random random = new Random();

	@Value("${robot.ecom-atendimento.enabled:false}")
	private boolean ecomSuporteEnabled;

	private static final int MAX_RANDOM_ENTITIES = 3;
	private static final List<String> METADATA_FIELDS = List.of("loguser", "logversion", "logrole");

	/**
	 * Resolve referências dinâmicas em command override, buscando dados do persistence-q.
	 *
	 * @param override Command override (pode conter referências)
	 * @return Novo Map com referências resolvidas (dados reais do persistence-q)
	 */
	public Map<String, Object> resolveReferences(CommandAttributeOverride override) {
		log.info("Resolvendo referências em command override: {}", override.getKey());

		Map<String, Object> resolvedOverrides = new LinkedHashMap<>();
		String queryTenantId = override.getEffectiveQueryTenantId();

		for (Map.Entry<String, Object> entry : override.getOverrides().entrySet()) {
			String attributeName = entry.getKey();
			Object value = entry.getValue();

			// Se não é Map, não é referência - usa valor literal
			if (!(value instanceof Map)) {
				log.debug("Atributo '{}' é valor literal (não é referência)", attributeName);
				resolvedOverrides.put(attributeName, value);
				continue;
			}

			@SuppressWarnings("unchecked")
			Map<String, Object> valueMap = (Map<String, Object>) value;

			// Verificar se é referência a entidade
			if (isEntityReference(valueMap)) {
				log.info("Atributo '{}' é referência a entidade - resolvendo...", attributeName);
				Object resolvedValue = resolveEntityReference(attributeName, valueMap, queryTenantId);
				resolvedOverrides.put(attributeName, resolvedValue);
			} else {
				// Não é referência - usar valor literal
				log.debug("Atributo '{}' é objeto literal (não é referência)", attributeName);
				resolvedOverrides.put(attributeName, value);
			}
		}

		log.info("Referências resolvidas: {} atributos processados", resolvedOverrides.size());
		return resolvedOverrides;
	}

	/**
	 * Verifica se um Map representa uma referência a entidade.
	 *
	 * LÓGICA ATUALIZADA COM FLAG EXPLÍCITA:
	 * - Se tem "_isReference": true → É referência (buscar do persistence-q)
	 * - Se tem "_isReference": false → NÃO é referência (usar valor literal)
	 * - Se NÃO tem "_isReference" (backward compatibility):
	 *   - Map vazio {} → referência aleatória
	 *   - Map com algum valor "" (string vazia) → referência
	 *   - Map sem valores vazios → objeto literal (não é referência)
	 *
	 * IMPORTANTE: Flag "_isReference" tem prioridade sobre heurística de valores vazios.
	 *
	 * @param valueMap Map a verificar
	 * @return true se é referência a entidade
	 */
	private boolean isEntityReference(Map<String, Object> valueMap) {
		// 1. Verificar flag explícita "_isReference" (tem prioridade)
		if (valueMap.containsKey("_isReference")) {
			Object isRefObj = valueMap.get("_isReference");
			boolean isReference = (isRefObj instanceof Boolean) && (Boolean) isRefObj;
			log.debug("Flag '_isReference' encontrada: {}", isReference);
			return isReference;
		}

		// 2. Backward compatibility: usar heurística de valores vazios
		// Map vazio → referência aleatória
		if (valueMap.isEmpty()) {
			return true;
		}

		// Verificar se há algum valor vazio ("") recursivamente
		return hasEmptyValues(valueMap);
	}

	/**
	 * Verifica recursivamente se há valores vazios ("") no Map.
	 *
	 * @param map Map a verificar
	 * @return true se encontrou algum valor vazio
	 */
	private boolean hasEmptyValues(Map<String, Object> map) {
		for (Object value : map.values()) {
			// String vazia → é referência
			if (value instanceof String && ((String) value).isEmpty()) {
				return true;
			}

			// Map aninhado → verificar recursivamente
			if (value instanceof Map) {
				@SuppressWarnings("unchecked")
				Map<String, Object> nestedMap = (Map<String, Object>) value;
				if (hasEmptyValues(nestedMap)) {
					return true;
				}
			}
		}

		// Nenhum valor vazio encontrado → não é referência
		return false;
	}

	/**
	 * Resolve referência a entidade, buscando do persistence-q.
	 *
	 * NOVA LÓGICA:
	 * - Se "id" tem valor não-vazio → busca por ID específico
	 * - Se "id" está vazio ("") ou não existe → busca aleatória
	 * - Retorna APENAS os campos definidos na estrutura do referenceMap
	 * - Valores vêm do persistence-q, mas estrutura vem do referenceMap
	 *
	 * @param attributeName Nome do atributo (ex: "cliente", "prestador")
	 * @param referenceMap Map da referência (ex: {"id": "", "nome": "", "docfiscal": {"tipo": "", "doc": ""}})
	 * @param queryTenantId Tenant ID para query
	 * @return Dados da entidade filtrados pela estrutura do referenceMap
	 */
	private Map<String, Object> resolveEntityReference(
			String attributeName,
			Map<String, Object> referenceMap,
			String queryTenantId) {

		// Determinar nome da entidade (usa _entityName se fornecido, senão usa attributeName)
		String entityName = (String) referenceMap.getOrDefault("_entityName", attributeName);
		log.debug("Nome da entidade: {} (atributo: {})", entityName, attributeName);

		// Verificar se tem ID específico (não-vazio)
		Object idObj = referenceMap.get("id");

		// Buscar entidade completa do persistence-q
		Map<String, Object> fullEntity;
		if (idObj != null && !isEmptyValue(idObj)) {
			// ID fornecido (não-vazio) → busca por ID específico
			fullEntity = resolveEntityById(entityName, idObj, queryTenantId);
		} else {
			// ID vazio ou não fornecido → busca aleatória (top 3, escolhe 1)
			fullEntity = resolveEntityRandomly(entityName, queryTenantId);
		}

		// Filtrar: manter apenas campos presentes na estrutura do referenceMap
		Map<String, Object> filteredEntity = filterByStructure(fullEntity, referenceMap);

		log.info("Entidade filtrada: mantidos {} campos de {} originais",
				filteredEntity.size(), fullEntity.size());

		return filteredEntity;
	}

	/**
	 * Filtra entidade do persistence-q mantendo apenas campos presentes na estrutura de referência.
	 *
	 * Exemplo:
	 * - fullEntity: {"id": 1, "nome": "João", "email": "j@mail.com", "telefone": "999", "docfiscal": {"tipo": "CPF", "doc": "123"}}
	 * - structure: {"id": "", "nome": "", "docfiscal": {"tipo": "", "doc": ""}}
	 * - resultado: {"id": 1, "nome": "João", "docfiscal": {"tipo": "CPF", "doc": "123"}}
	 *
	 * @param fullEntity Entidade completa do persistence-q
	 * @param structure Estrutura de referência (define quais campos manter)
	 * @return Map filtrado com apenas os campos presentes na estrutura
	 */
	private Map<String, Object> filterByStructure(Map<String, Object> fullEntity, Map<String, Object> structure) {
		Map<String, Object> filtered = new LinkedHashMap<>();

		for (Map.Entry<String, Object> entry : structure.entrySet()) {
			String key = entry.getKey();
			Object structureValue = entry.getValue();

			// Ignorar campos de metadata (não são campos reais da entidade)
			if ("_entityName".equals(key) || "_isReference".equals(key)) {
				continue;
			}

			// Se campo não existe na entidade completa, pular
			if (!fullEntity.containsKey(key)) {
				log.warn("Campo '{}' definido na estrutura não existe na entidade do persistence-q", key);
				continue;
			}

			Object entityValue = fullEntity.get(key);

			// Se valor na estrutura é Map → filtrar recursivamente
			if (structureValue instanceof Map && entityValue instanceof Map) {
				@SuppressWarnings("unchecked")
				Map<String, Object> structureMap = (Map<String, Object>) structureValue;
				@SuppressWarnings("unchecked")
				Map<String, Object> entityMap = (Map<String, Object>) entityValue;

				filtered.put(key, filterByStructure(entityMap, structureMap));
			} else {
				// Valor simples → copiar diretamente da entidade
				filtered.put(key, entityValue);
			}
		}

		return filtered;
	}

	/**
	 * Verifica se um valor é considerado vazio.
	 *
	 * @param value Valor a verificar
	 * @return true se é vazio
	 */
	private boolean isEmptyValue(Object value) {
		if (value == null) {
			return true;
		}
		if (value instanceof String) {
			return ((String) value).isEmpty();
		}
		return false;
	}

	/**
	 * Resolve entidade por ID específico.
	 *
	 * @param entityName Nome da entidade
	 * @param idObj ID da entidade (pode ser Long, Integer ou String)
	 * @param queryTenantId Tenant ID
	 * @return Dados da entidade
	 */
	private Map<String, Object> resolveEntityById(String entityName, Object idObj, String queryTenantId) {
		// Roteamento condicional: ecom.suporte vs persistence-q
		if (ecomSuporteEnabled && isEcomSuporteEntity(entityName)) {
			return resolveEntityByIdFromEcomSuporte(entityName, idObj, queryTenantId);
		}

		// LÓGICA EXISTENTE MANTIDA (persistence-q)
		Long id = convertToLong(idObj);
		log.info("Buscando entidade por ID: entity={}, id={}, tenantId={}", entityName, id, queryTenantId);

		ProjectionClient projectionClient = projectionClientFactory.getClient(entityName);
		ProjectionState state = projectionClient.queryById(entityName, id, queryTenantId);
		Map<String, Object> entity = state.getRawData();

		// Filtrar metadata
		Map<String, Object> filtered = filterMetadata(entity);

		log.info("Entidade encontrada: entity={}, id={}, campos={}", entityName, id, filtered.size());
		return filtered;
	}

	/**
	 * Resolve entidade aleatoriamente (busca top 3, escolhe 1).
	 *
	 * @param entityName Nome da entidade
	 * @param queryTenantId Tenant ID
	 * @return Dados da entidade escolhida
	 */
	private Map<String, Object> resolveEntityRandomly(String entityName, String queryTenantId) {
		// Roteamento condicional: ecom.suporte vs persistence-q
		if (ecomSuporteEnabled && isEcomSuporteEntity(entityName)) {
			return resolveEntityRandomlyFromEcomSuporte(entityName, queryTenantId);
		}

		// LÓGICA EXISTENTE MANTIDA (persistence-q)
		log.info("Buscando entidade aleatória: entity={}, maxResults={}, tenantId={}",
				entityName, MAX_RANDOM_ENTITIES, queryTenantId);

		ProjectionClient projectionClient = projectionClientFactory.getClient(entityName);
		List<ProjectionState> states = projectionClient.queryAll(entityName, queryTenantId, MAX_RANDOM_ENTITIES);

		if (states.isEmpty()) {
			throw new IllegalStateException(
					"Nenhuma entidade encontrada para referência aleatória: " + entityName);
		}

		// Escolher aleatoriamente
		int index = states.size() == 1 ? 0 : random.nextInt(states.size());
		Map<String, Object> chosen = states.get(index).getRawData();

		// Filtrar metadata
		Map<String, Object> filtered = filterMetadata(chosen);

		log.info("Entidade escolhida aleatoriamente: entity={}, id={}, índice={}/{}, campos={}",
				entityName, chosen.get("id"), index + 1, states.size(), filtered.size());

		return filtered;
	}

	/**
	 * Filtra campos de metadata (loguser, logversion, logrole).
	 *
	 * @param entity Dados da entidade
	 * @return Nova map sem metadata
	 */
	private Map<String, Object> filterMetadata(Map<String, Object> entity) {
		Map<String, Object> filtered = new HashMap<>(entity);

		for (String metadataField : METADATA_FIELDS) {
			if (filtered.remove(metadataField) != null) {
				log.debug("Removido campo de metadata: {}", metadataField);
			}
		}

		return filtered;
	}

	/**
	 * Converte Object para Long (suporta Integer, Long, String).
	 *
	 * @param obj Objeto a converter
	 * @return Long
	 */
	private Long convertToLong(Object obj) {
		if (obj instanceof Long) {
			return (Long) obj;
		} else if (obj instanceof Integer) {
			return ((Integer) obj).longValue();
		} else if (obj instanceof String) {
			return Long.parseLong((String) obj);
		} else {
			throw new IllegalArgumentException(
					"ID inválido: tipo não suportado: " + obj.getClass().getName());
		}
	}

	// ===========================================================================================
	// MÉTODOS AUXILIARES PARA INTEGRAÇÃO COM ECOM.SUPORTE
	// ===========================================================================================

	/**
	 * Verifica se entidade é suportada pelo ecom.suporte.
	 *
	 * @param entityName Nome da entidade
	 * @return true se é entidade suportada
	 */
	private boolean isEcomSuporteEntity(String entityName) {
		return List.of("cliente", "prestador", "servico", "servicodeprestador", "veiculo")
				.contains(entityName.toLowerCase());
	}

	/**
	 * Mapeia nome de entidade para endpoint do ecom.suporte.
	 *
	 * Exemplos:
	 * - cliente → clientes
	 * - prestador → prestadores
	 * - servico → servicos
	 *
	 * @param entityName Nome da entidade
	 * @return Endpoint correspondente
	 */
	private String mapEntityNameToEcomSuporteEndpoint(String entityName) {
		Map<String, String> mapping = Map.of(
				"cliente", "clientes",
				"prestador", "prestadores",
				"servico", "servicos",
				"servicodeprestador", "servicodeprestador",
				"veiculo", "veiculos"
		);
		return mapping.getOrDefault(entityName.toLowerCase(), entityName + "s");
	}

	/**
	 * Retorna token de autenticação atual.
	 * MESMO PADRÃO usado em PersistenceQProjectionClient.
	 *
	 * @return Token JWT
	 * @throws IllegalStateException se usuário não autenticado
	 */
	private String getCurrentToken() {
		if (!authService.isAuthenticated()) {
			throw new IllegalStateException(
					"Usuário não autenticado. Faça login primeiro: POST /auth/login");
		}
		return authService.getCurrentToken();
	}

	/**
	 * Resolve entidade por ID via ecom.suporte.
	 * MANTÉM toda lógica de filtragem/processamento existente.
	 *
	 * @param entityName Nome da entidade
	 * @param idObj ID da entidade
	 * @param queryTenantId Tenant ID
	 * @return Dados da entidade
	 */
	private Map<String, Object> resolveEntityByIdFromEcomSuporte(
			String entityName, Object idObj, String queryTenantId) {

		log.debug("Resolvendo {} por id={} via ecom.suporte", entityName, idObj);

		String endpoint = mapEntityNameToEcomSuporteEndpoint(entityName);
		String token = getCurrentToken();
		String id = idObj.toString();

		// Buscar entidade via EcomSuporteClient
		Map<String, Object> entity = ecomSuporteClient.findById(endpoint, id, token, queryTenantId);

		// Parse JSON string fields (telefone, whatsapp, endereco, docfiscal) → Map
		entity = parseJsonStringFields(entity);

		log.info("Entidade resolvida via ecom.suporte: {} id={}", entityName, id);
		return entity;
	}

	/**
	 * Resolve entidade aleatória via ecom.suporte (USA ENDPOINT PAGINADO).
	 * MANTÉM toda lógica de seleção aleatória/filtragem existente.
	 *
	 * @param entityName Nome da entidade
	 * @param queryTenantId Tenant ID
	 * @return Dados da entidade escolhida
	 */
	private Map<String, Object> resolveEntityRandomlyFromEcomSuporte(
			String entityName, String queryTenantId) {

		log.debug("Resolvendo {} aleatório via ecom.suporte (max={})", entityName, MAX_RANDOM_ENTITIES);

		String endpoint = mapEntityNameToEcomSuporteEndpoint(entityName);
		String token = getCurrentToken();

		// USAR ENDPOINT PAGINADO (page=0, size=MAX_RANDOM_ENTITIES)
		List<Map<String, Object>> entities = ecomSuporteClient.findAllPaginated(
				endpoint, token, queryTenantId, 0, MAX_RANDOM_ENTITIES);

		if (entities.isEmpty()) {
			throw new IllegalStateException("Nenhuma entidade disponível para random: " + entityName);
		}

		// Selecionar aleatoriamente (MESMO ALGORITMO existente)
		int randomIndex = random.nextInt(entities.size());
		Map<String, Object> selected = entities.get(randomIndex);

		// Parse JSON string fields
		selected = parseJsonStringFields(selected);

		log.info("Entidade aleatória selecionada via ecom.suporte: {} (index={}/{})",
				entityName, randomIndex, entities.size());

		return selected;
	}

	/**
	 * Converte campos JSON string em Maps (telefone, whatsapp, endereco, docfiscal).
	 * ecom.suporte retorna esses campos como strings JSON que precisam ser parseadas.
	 *
	 * @param entity Entidade com campos JSON string
	 * @return Entidade com campos parseados
	 */
	private Map<String, Object> parseJsonStringFields(Map<String, Object> entity) {
		List<String> jsonStringFields = List.of("telefone", "whatsapp", "endereco", "docfiscal");

		for (String fieldName : jsonStringFields) {
			Object value = entity.get(fieldName);
			if (value instanceof String) {
				try {
					// Parse JSON string → Map
					@SuppressWarnings("unchecked")
					Map<String, Object> parsed = objectMapper.readValue((String) value, Map.class);
					entity.put(fieldName, parsed);
					log.debug("Campo '{}' parseado de JSON string → Map", fieldName);
				} catch (Exception e) {
					log.warn("Falha ao parsear campo '{}': {}", fieldName, e.getMessage());
					// Manter valor original se parsing falhar
				}
			}
		}

		return entity;
	}
}
