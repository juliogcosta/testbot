package com.yc.robot.core.parser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.yc.robot.core.domain.entity.AccessControl;
import com.yc.robot.core.domain.entity.EntityAttribute;
import com.yc.robot.core.domain.entity.EntityConfig;
import com.yc.robot.core.domain.entity.EntityDefinition;
import com.yc.robot.core.domain.entity.EntitySchema;

import lombok.extern.slf4j.Slf4j;

/**
 * Parser de schema de entidades (JSON do Redis → modelo de domínio).
 *
 * Responsabilidades:
 * - Parsear JSON do Redis em EntitySchema
 * - Validar estrutura JSON
 * - Filtrar atributos com _metadata: true
 * - Tratar valores ausentes (defaults seguros)
 */
@Slf4j
@Component
public class EntitySchemaParser {

	/**
	 * Parseia JSON do Redis em EntitySchema.
	 *
	 * Estrutura esperada:
	 * {
	 *   "schema": {
	 *     "name": "nome-do-schema",
	 *     "entities": {
	 *       "cliente": {...},
	 *       "prestador": {...}
	 *     }
	 *   }
	 * }
	 *
	 * @param schemaJson JSON do Redis
	 * @param tenantId Tenant ID
	 * @param redisKey Chave Redis usada
	 * @return EntitySchema parseado
	 * @throws RuntimeException se estrutura inválida
	 */
	public EntitySchema parse(JsonNode schemaJson, String tenantId, String redisKey) {
		log.info("Parseando entity schema (tenantId={})", tenantId);

		try {
			// Validar estrutura raiz
			if (!schemaJson.has("schema")) {
				throw new RuntimeException("Nó 'schema' não encontrado no JSON");
			}

			JsonNode schemaNode = schemaJson.get("schema");

			// Extrair nome do schema
			String schemaName = schemaNode.has("name") ? schemaNode.get("name").asText() : "unknown";

			// Validar nó "entities"
			if (!schemaNode.has("entities")) {
				throw new RuntimeException("Nó 'schema.entities' não encontrado no JSON");
			}

			JsonNode entitiesNode = schemaNode.get("entities");
			if (entitiesNode.isEmpty()) {
				throw new RuntimeException("Nó 'schema.entities' está vazio");
			}

			// Parsear entidades
			Map<String, EntityDefinition> entities = parseEntities(entitiesNode);

			// Construir EntitySchema
			EntitySchema entitySchema = EntitySchema.builder()
					.schemaName(schemaName)
					.tenantId(tenantId)
					.entities(entities)
					.loadedAt(Instant.now())
					.redisKey(redisKey)
					.build();

			log.info("Entity schema parseado com sucesso: schemaName={}, entities={}, totalAttributes={}",
					schemaName, entities.size(), entitySchema.getTotalAttributeCount());

			return entitySchema;

		} catch (Exception e) {
			log.error("Erro ao parsear entity schema: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao parsear entity schema: " + e.getMessage(), e);
		}
	}

	/**
	 * Parseia todas as entidades.
	 *
	 * @param entitiesNode JsonNode com entidades
	 * @return Map: entityName → EntityDefinition
	 */
	private Map<String, EntityDefinition> parseEntities(JsonNode entitiesNode) {
		Map<String, EntityDefinition> entities = new HashMap<>();

		entitiesNode.fieldNames().forEachRemaining(entityName -> {
			log.debug("Parseando entidade: {}", entityName);
			JsonNode entityNode = entitiesNode.get(entityName);
			EntityDefinition entityDef = parseEntity(entityName, entityNode);
			entities.put(entityName, entityDef);
		});

		return entities;
	}

	/**
	 * Parseia uma entidade.
	 *
	 * @param entityName Nome da entidade (ex: "cliente")
	 * @param entityNode JsonNode com definição da entidade
	 * @return EntityDefinition
	 */
	private EntityDefinition parseEntity(String entityName, JsonNode entityNode) {
		// Parsear atributos
		Map<String, EntityAttribute> attributes = new HashMap<>();
		if (entityNode.has("attributes")) {
			attributes = parseAttributes(entityNode.get("attributes"));
		}

		// Parsear associações (estrutura livre)
		Map<String, Object> associations = new HashMap<>();
		if (entityNode.has("associations")) {
			associations = parseGenericMap(entityNode.get("associations"));
		}

		// Parsear componentes (estrutura livre)
		Map<String, Object> components = new HashMap<>();
		if (entityNode.has("components")) {
			components = parseGenericMap(entityNode.get("components"));
		}

		// Parsear configuração (_conf)
		EntityConfig config = null;
		if (entityNode.has("_conf")) {
			config = parseConfig(entityNode.get("_conf"));
		}

		return EntityDefinition.builder()
				.name(entityName)
				.attributes(attributes)
				.associations(associations)
				.components(components)
				.config(config)
				.build();
	}

	/**
	 * Parseia atributos da entidade.
	 *
	 * @param attributesNode JsonNode com atributos
	 * @return Map: attributeName → EntityAttribute
	 */
	private Map<String, EntityAttribute> parseAttributes(JsonNode attributesNode) {
		Map<String, EntityAttribute> attributes = new HashMap<>();

		attributesNode.fieldNames().forEachRemaining(attrName -> {
			JsonNode attrNode = attributesNode.get(attrName);
			EntityAttribute attribute = parseAttribute(attrName, attrNode);
			attributes.put(attrName, attribute);
		});

		log.debug("Parseados {} atributos", attributes.size());
		return attributes;
	}

	/**
	 * Parseia um atributo.
	 *
	 * @param attrName Nome do atributo
	 * @param attrNode JsonNode com definição do atributo
	 * @return EntityAttribute
	 */
	private EntityAttribute parseAttribute(String attrName, JsonNode attrNode) {
		String type = attrNode.has("type") ? attrNode.get("type").asText() : "String";
		Integer sqlType = attrNode.has("sqlType") ? attrNode.get("sqlType").asInt() : null;
		boolean nullable = attrNode.has("nullable") && attrNode.get("nullable").asBoolean();
		boolean unique = attrNode.has("unique") && attrNode.get("unique").asBoolean();
		Integer length = attrNode.has("length") ? attrNode.get("length").asInt() : null;
		String comment = attrNode.has("comment") ? attrNode.get("comment").asText() : "";
		boolean metadata = attrNode.has("_metadata") && attrNode.get("_metadata").asBoolean();

		// Default value (pode ser String, Number, Boolean, null)
		Object defaultValue = null;
		if (attrNode.has("default")) {
			JsonNode defaultNode = attrNode.get("default");
			if (defaultNode.isTextual()) {
				defaultValue = defaultNode.asText();
			} else if (defaultNode.isNumber()) {
				defaultValue = defaultNode.numberValue();
			} else if (defaultNode.isBoolean()) {
				defaultValue = defaultNode.asBoolean();
			}
		}

		return EntityAttribute.builder()
				.name(attrName)
				.type(type)
				.sqlType(sqlType)
				.nullable(nullable)
				.unique(unique)
				.length(length)
				.defaultValue(defaultValue)
				.comment(comment)
				.metadata(metadata)
				.build();
	}

	/**
	 * Parseia configuração da entidade (_conf).
	 *
	 * @param confNode JsonNode com _conf
	 * @return EntityConfig
	 */
	private EntityConfig parseConfig(JsonNode confNode) {
		String type = confNode.has("type") ? confNode.get("type").asText() : "entity";
		String dbType = confNode.has("dbType") ? confNode.get("dbType").asText() : "sql";
		boolean concurrencyControl = confNode.has("concurrencyControl")
				&& confNode.get("concurrencyControl").asBoolean();
		String comment = confNode.has("comment") ? confNode.get("comment").asText() : "";
		String superEntity = confNode.has("superEntity") ? confNode.get("superEntity").asText() : "";
		String superEntityStrategy = confNode.has("superEntityStrategy")
				? confNode.get("superEntityStrategy").asText()
				: "";

		// Parsear accessControl
		AccessControl accessControl = null;
		if (confNode.has("accessControl")) {
			accessControl = parseAccessControl(confNode.get("accessControl"));
		}

		return EntityConfig.builder()
				.type(type)
				.dbType(dbType)
				.concurrencyControl(concurrencyControl)
				.comment(comment)
				.superEntity(superEntity)
				.superEntityStrategy(superEntityStrategy)
				.accessControl(accessControl)
				.build();
	}

	/**
	 * Parseia controle de acesso (accessControl).
	 *
	 * @param accessControlNode JsonNode com accessControl
	 * @return AccessControl
	 */
	private AccessControl parseAccessControl(JsonNode accessControlNode) {
		List<String> read = new ArrayList<>();
		if (accessControlNode.has("read")) {
			JsonNode readNode = accessControlNode.get("read");
			readNode.forEach(roleNode -> read.add(roleNode.asText()));
		}

		List<String> write = new ArrayList<>();
		if (accessControlNode.has("write")) {
			JsonNode writeNode = accessControlNode.get("write");
			writeNode.forEach(roleNode -> write.add(roleNode.asText()));
		}

		return AccessControl.builder()
				.read(read)
				.write(write)
				.build();
	}

	/**
	 * Parseia Map genérico (para associations, components, etc.).
	 *
	 * @param node JsonNode
	 * @return Map<String, Object> genérico
	 */
	private Map<String, Object> parseGenericMap(JsonNode node) {
		Map<String, Object> map = new HashMap<>();

		if (node.isObject()) {
			node.fieldNames().forEachRemaining(fieldName -> {
				JsonNode fieldNode = node.get(fieldName);
				map.put(fieldName, fieldNode.toString()); // Serializar como String por ora
			});
		}

		return map;
	}
}
