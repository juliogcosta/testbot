package com.yc.robot.core.parser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.spec.EventSpec;
import com.yc.robot.core.domain.spec.ValueObjectSpec;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Parser de especificações do write model (CQRS).
 *
 * Responsável por transformar JSON bruto do Redis em modelo de domínio tipado (AggregateSpecification).
 * Estrutura do write model:
 * {
 *   "yc.ecomigo": {                        // Raiz: org.project
 *     "aggregate": {
 *       "assistencia.atendimento": {       // Chave: boundedContext.aggregateType
 *         "org": {...},
 *         "project": {...},
 *         "schema": {...},
 *         "boundedContext": {...},
 *         "tenantId": {...},
 *         "type": "atendimento",
 *         "command": {...},
 *         "event": {...}
 *       }
 *     }
 *   }
 * }
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WriteModelParser {

	/**
	 * Parseia o write model completo para AggregateSpecification.
	 *
	 * @param writeModelJson JSON do write model (carregado do Redis)
	 * @return AggregateSpecification populada com todos os dados do write model
	 * @throws RuntimeException se houver erro no parsing
	 */
	public AggregateSpecification parse(JsonNode writeModelJson) {
		log.debug("Iniciando parsing do write model");

		try {
			// 1. Extrair raiz (yc.ecomigo)
			String rootKey = extractRootKey(writeModelJson);
			log.debug("Root key encontrada: {}", rootKey);

			JsonNode rootNode = writeModelJson.get(rootKey);
			if (rootNode == null) {
				throw new RuntimeException("Root node não encontrado: " + rootKey);
			}

			// 2. Extrair nó 'aggregate'
			JsonNode aggregateContainerNode = rootNode.get("aggregate");
			if (aggregateContainerNode == null || !aggregateContainerNode.isObject()) {
				throw new RuntimeException("Nó 'aggregate' não encontrado ou não é um objeto");
			}

			// 3. Extrair chave do agregado (assistencia.atendimento)
			String aggregateKey = extractAggregateKey(aggregateContainerNode);
			log.debug("Aggregate key encontrada: {}", aggregateKey);

			JsonNode aggregateNode = aggregateContainerNode.get(aggregateKey);
			if (aggregateNode == null) {
				throw new RuntimeException("Aggregate node não encontrado: " + aggregateKey);
			}

			// 4. Criar AggregateSpecification e popular metadados
			AggregateSpecification aggSpec = AggregateSpecification.builder().build();

			parseRootKey(rootKey, aggSpec);
			parseAggregateKey(aggregateKey, aggSpec);
			parseMetadata(aggregateNode, aggSpec);

			// 5. Parsear comandos
			JsonNode commandsNode = aggregateNode.get("command");
			if (commandsNode != null && commandsNode.isObject()) {
				parseCommands(commandsNode, aggSpec);
			} else {
				log.warn("Nó 'command' não encontrado ou não é um objeto");
			}

			// 6. Parsear eventos
			JsonNode eventsNode = aggregateNode.get("event");
			if (eventsNode != null && eventsNode.isObject()) {
				parseEvents(eventsNode, aggSpec);
			} else {
				log.warn("Nó 'event' não encontrado ou não é um objeto");
			}

			log.info("Write model parseado com sucesso: {} comandos, {} eventos",
					aggSpec.getCommands().size(), aggSpec.getEvents().size());

			return aggSpec;

		} catch (Exception e) {
			log.error("Erro ao parsear write model: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao parsear write model: " + e.getMessage(), e);
		}
	}

	/**
	 * Extrai a chave raiz do write model (formato: "org.project").
	 * Ex: "yc.ecomigo"
	 */
	private String extractRootKey(JsonNode writeModelJson) {
		Iterator<String> fieldNames = writeModelJson.fieldNames();
		if (!fieldNames.hasNext()) {
			throw new RuntimeException("Write model JSON está vazio");
		}
		return fieldNames.next();
	}

	/**
	 * Extrai a chave do agregado (formato: "boundedContext.aggregateType").
	 * Ex: "assistencia.atendimento"
	 */
	private String extractAggregateKey(JsonNode aggregateContainerNode) {
		Iterator<String> fieldNames = aggregateContainerNode.fieldNames();
		if (!fieldNames.hasNext()) {
			throw new RuntimeException("Nó 'aggregate' não contém nenhum agregado");
		}
		return fieldNames.next();
	}

	/**
	 * Parseia a chave raiz e popula orgName e projectName.
	 * Ex: "yc.ecomigo" → orgName="yc", projectName="ecomigo"
	 */
	private void parseRootKey(String rootKey, AggregateSpecification aggSpec) {
		String[] parts = rootKey.split("\\.");
		if (parts.length != 2) {
			throw new RuntimeException("Root key inválida (esperado 'org.project'): " + rootKey);
		}
		aggSpec.setOrgName(parts[0]);
		aggSpec.setProjectName(parts[1]);
	}

	/**
	 * Parseia a chave do agregado e popula boundedContextName e aggregateType.
	 * Ex: "assistencia.atendimento" → boundedContextName="assistencia", aggregateType="atendimento"
	 */
	private void parseAggregateKey(String aggregateKey, AggregateSpecification aggSpec) {
		String[] parts = aggregateKey.split("\\.");
		if (parts.length != 2) {
			throw new RuntimeException(
					"Aggregate key inválida (esperado 'boundedContext.aggregateType'): " + aggregateKey);
		}
		aggSpec.setBoundedContextName(parts[0]);
		aggSpec.setAggregateType(parts[1]);
	}

	/**
	 * Parseia metadados do agregado (schema, boundedContext, tenantId, type).
	 */
	private void parseMetadata(JsonNode aggregateNode, AggregateSpecification aggSpec) {
		// schema
		JsonNode schemaNode = aggregateNode.get("schema");
		if (schemaNode != null) {
			aggSpec.setWriteModelSchema(getTextOrNull(schemaNode, "forWriteModel.name"));
			aggSpec.setReadModelSchema(getTextOrNull(schemaNode, "forReadModel.name"));
		}

		// boundedContext
		JsonNode bcNode = aggregateNode.get("boundedContext");
		if (bcNode != null) {
			// boundedContextName já foi preenchido via aggregateKey
			aggSpec.setBoundedContextComment(getTextOrNull(bcNode, "comment"));
		}

		// tenantId
		JsonNode tenantNode = aggregateNode.get("tenantId");
		if (tenantNode != null) {
			aggSpec.setWriteModelTenantId(getTextOrNull(tenantNode, "forWriteModel"));
			aggSpec.setReadModelTenantId(getTextOrNull(tenantNode, "forReadModel"));
		}

		// type (já preenchido via aggregateKey, mas pode confirmar)
		String type = getTextOrNull(aggregateNode, "type");
		if (type != null && !type.equals(aggSpec.getAggregateType())) {
			log.warn("Type do agregado difere da chave: type={}, aggregateType={}",
					type, aggSpec.getAggregateType());
		}

		log.debug("Metadados parseados: org={}, project={}, boundedContext={}, aggregate={}, tenantId={}",
				aggSpec.getOrgName(), aggSpec.getProjectName(), aggSpec.getBoundedContextName(),
				aggSpec.getAggregateType(), aggSpec.getWriteModelTenantId());
	}

	/**
	 * Parseia todos os comandos do agregado.
	 */
	private void parseCommands(JsonNode commandsNode, AggregateSpecification aggSpec) {
		log.debug("Parseando comandos...");
		Iterator<Map.Entry<String, JsonNode>> commandsIterator = commandsNode.fields();

		while (commandsIterator.hasNext()) {
			Map.Entry<String, JsonNode> entry = commandsIterator.next();
			String commandName = entry.getKey();
			JsonNode commandNode = entry.getValue();

			log.debug("Parseando comando: {}", commandName);
			CommandSpec cmdSpec = parseCommand(commandName, commandNode);
			aggSpec.addCommand(cmdSpec);
		}
	}

	/**
	 * Parseia um comando individual.
	 */
	private CommandSpec parseCommand(String commandName, JsonNode commandNode) {
		CommandSpec cmdSpec = CommandSpec.builder()
				.name(commandName)
				.build();

		// endState
		cmdSpec.setEndState(getTextOrNull(commandNode, "endState"));

		// fromState (array)
		cmdSpec.setFromState(parseStringArray(commandNode.get("fromState")));

		// roles (array)
		cmdSpec.setRoles(parseStringArray(commandNode.get("roles")));

		// coordination (JSON bruto)
		JsonNode coordNode = commandNode.get("coordination");
		if (coordNode != null && coordNode.isObject()) {
			cmdSpec.setCoordination(jsonNodeToMap(coordNode));
		}

		// br (business rules - JSON bruto)
		JsonNode brNode = commandNode.get("br");
		if (brNode != null && brNode.isObject()) {
			cmdSpec.setBusinessRules(jsonNodeToMap(brNode));
		}

		// data (attributes, valueObjects)
		JsonNode dataNode = commandNode.get("data");
		if (dataNode != null && dataNode.isObject()) {
			parseCommandData(dataNode, cmdSpec);
		}

		return cmdSpec;
	}

	/**
	 * Parseia a seção "data" de um comando (attributes, valueObjects single/multiple).
	 */
	private void parseCommandData(JsonNode dataNode, CommandSpec cmdSpec) {
		// Attributes simples
		JsonNode attributesNode = dataNode.get("attribute");
		if (attributesNode != null && attributesNode.isObject()) {
			log.debug("Parseando {} atributos para comando '{}'",
				attributesNode.size(), cmdSpec.getName());
			Iterator<Map.Entry<String, JsonNode>> attrIterator = attributesNode.fields();
			while (attrIterator.hasNext()) {
				Map.Entry<String, JsonNode> entry = attrIterator.next();
				log.debug("  - Atributo: {}", entry.getKey());
				AttributeSpec attrSpec = parseAttribute(entry.getKey(), entry.getValue());
				cmdSpec.addAttribute(attrSpec);
			}
		} else {
			log.debug("Nenhum atributo definido para comando '{}'", cmdSpec.getName());
		}

		// ValueObjects
		JsonNode voNode = dataNode.get("valueObject");
		if (voNode != null && voNode.isObject()) {
			// ValueObjects single
			JsonNode singleNode = voNode.get("single");
			if (singleNode != null && singleNode.isObject()) {
				Iterator<Map.Entry<String, JsonNode>> voIterator = singleNode.fields();
				while (voIterator.hasNext()) {
					Map.Entry<String, JsonNode> entry = voIterator.next();
					ValueObjectSpec voSpec = parseValueObject(entry.getKey(), entry.getValue(), false);
					cmdSpec.addSingleValueObject(voSpec);
				}
			}

			// ValueObjects multiple
			JsonNode multipleNode = voNode.get("multiple");
			if (multipleNode != null && multipleNode.isObject()) {
				Iterator<Map.Entry<String, JsonNode>> voIterator = multipleNode.fields();
				while (voIterator.hasNext()) {
					Map.Entry<String, JsonNode> entry = voIterator.next();
					ValueObjectSpec voSpec = parseValueObject(entry.getKey(), entry.getValue(), true);
					cmdSpec.addMultipleValueObject(voSpec);
				}
			}
		}
	}

	/**
	 * Parseia um atributo individual.
	 */
	private AttributeSpec parseAttribute(String name, JsonNode attrNode) {
		return AttributeSpec.builder()
				.name(name)
				.type(getTextOrNull(attrNode, "type"))
				.length(getIntOrNull(attrNode, "length"))
				.nullable(getBooleanOrDefault(attrNode, "nullable", true))
				.comment(getTextOrNull(attrNode, "comment"))
				.build();
	}

	/**
	 * Parseia um valueObject (objeto ou array de objetos).
	 *
	 * Há dois tipos de valueObjects:
	 * 1. Primitivo: Tem campo "type" (ex: "ocorrencias": {"type": "Text", "nullable": false})
	 *    → Cria UM AttributeSpec com o nome do valueObject
	 * 2. Composto: Não tem campo "type" (ex: "cliente": {"id": {...}, "nome": {...}})
	 *    → Cria AttributeSpec para cada campo interno
	 */
	private ValueObjectSpec parseValueObject(String name, JsonNode voNode, boolean isMultiple) {
		ValueObjectSpec voSpec = ValueObjectSpec.builder()
				.name(name)
				.multiple(isMultiple)
				.build();

		if (!voNode.isObject()) {
			return voSpec;
		}

		// Verificar se é valueObject primitivo (tem campo "type")
		if (voNode.has("type")) {
			// ValueObject primitivo: o próprio voNode é um atributo
			AttributeSpec attrSpec = AttributeSpec.builder()
					.name(name) // Usa o nome do valueObject como nome do atributo
					.type(getTextOrNull(voNode, "type"))
					.length(getIntOrNull(voNode, "length"))
					.nullable(getBooleanOrDefault(voNode, "nullable", true))
					.comment(getTextOrNull(voNode, "comment"))
					.build();
			voSpec.addAttribute(attrSpec);
		} else {
			// ValueObject composto: iterar pelos campos internos
			Iterator<Map.Entry<String, JsonNode>> attrIterator = voNode.fields();
			while (attrIterator.hasNext()) {
				Map.Entry<String, JsonNode> entry = attrIterator.next();
				AttributeSpec attrSpec = parseAttribute(entry.getKey(), entry.getValue());
				voSpec.addAttribute(attrSpec);
			}
		}

		return voSpec;
	}

	/**
	 * Parseia todos os eventos do agregado.
	 */
	private void parseEvents(JsonNode eventsNode, AggregateSpecification aggSpec) {
		log.debug("Parseando eventos...");
		Iterator<Map.Entry<String, JsonNode>> eventsIterator = eventsNode.fields();

		while (eventsIterator.hasNext()) {
			Map.Entry<String, JsonNode> entry = eventsIterator.next();
			String eventType = entry.getKey();
			JsonNode eventNode = entry.getValue();

			log.debug("Parseando evento: {}", eventType);
			EventSpec eventSpec = parseEvent(eventType, eventNode);
			aggSpec.addEvent(eventSpec);
		}
	}

	/**
	 * Parseia um evento individual.
	 */
	private EventSpec parseEvent(String eventType, JsonNode eventNode) {
		EventSpec.EventSpecBuilder builder = EventSpec.builder()
				.type(eventType)
				.whenAttribute(getTextOrNull(eventNode, "whenAttribute"));

		// domainBus
		JsonNode domainBusNode = eventNode.get("domainBus");
		if (domainBusNode != null && domainBusNode.isObject()) {
			// triggerProjection (array de strings)
			JsonNode triggerProjNode = domainBusNode.get("triggerProjection");
			if (triggerProjNode != null && triggerProjNode.isArray()) {
				builder.triggerProjection(parseStringArray(triggerProjNode));
			}

			// triggerDomain (array de objetos)
			JsonNode triggerDomNode = domainBusNode.get("triggerDomain");
			if (triggerDomNode != null && triggerDomNode.isArray()) {
				List<EventSpec.DomainTrigger> triggers = new ArrayList<>();
				for (JsonNode triggerNode : triggerDomNode) {
					EventSpec.DomainTrigger trigger = EventSpec.DomainTrigger.builder()
							.boundedContext(getTextOrNull(triggerNode, "boundedContext"))
							.aggregate(getTextOrNull(triggerNode, "aggregate"))
							.event(getTextOrNull(triggerNode, "event"))
							.enabled("true".equalsIgnoreCase(getTextOrNull(triggerNode, "enabled")))
							.build();
					triggers.add(trigger);
				}
				builder.triggerDomain(triggers);
			}
		}

		return builder.build();
	}

	// ==================== Métodos Utilitários ====================

	/**
	 * Extrai texto de um campo JSON (retorna null se não existir ou não for texto).
	 */
	private String getTextOrNull(JsonNode node, String fieldName) {
		if (node == null) {
			return null;
		}
		JsonNode fieldNode = node.get(fieldName);
		return (fieldNode != null && fieldNode.isTextual()) ? fieldNode.asText() : null;
	}

	/**
	 * Extrai inteiro de um campo JSON (retorna null se não existir ou não for número).
	 */
	private Integer getIntOrNull(JsonNode node, String fieldName) {
		if (node == null) {
			return null;
		}
		JsonNode fieldNode = node.get(fieldName);
		return (fieldNode != null && fieldNode.isNumber()) ? fieldNode.asInt() : null;
	}

	/**
	 * Extrai boolean de um campo JSON (retorna default se não existir).
	 */
	private boolean getBooleanOrDefault(JsonNode node, String fieldName, boolean defaultValue) {
		if (node == null) {
			return defaultValue;
		}
		JsonNode fieldNode = node.get(fieldName);
		return (fieldNode != null && fieldNode.isBoolean()) ? fieldNode.asBoolean() : defaultValue;
	}

	/**
	 * Parseia array de strings JSON.
	 */
	private List<String> parseStringArray(JsonNode arrayNode) {
		List<String> result = new ArrayList<>();
		if (arrayNode != null && arrayNode.isArray()) {
			for (JsonNode item : arrayNode) {
				if (item.isTextual()) {
					result.add(item.asText());
				}
			}
		}
		return result;
	}

	/**
	 * Converte JsonNode (objeto) para Map<String, Object>.
	 * Usado para coordination e businessRules (mantidos como JSON bruto).
	 */
	private Map<String, Object> jsonNodeToMap(JsonNode node) {
		Map<String, Object> map = new HashMap<>();
		if (node != null && node.isObject()) {
			Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
			while (fields.hasNext()) {
				Map.Entry<String, JsonNode> entry = fields.next();
				map.put(entry.getKey(), entry.getValue());
			}
		}
		return map;
	}
}
