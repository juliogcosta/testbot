package com.yc.robot.core.parser;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.yc.robot.core.domain.spec.EntityAttributeSpec;
import com.yc.robot.core.domain.spec.EntitySpec;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Parser de especificações do read model (projeção).
 *
 * Responsável por transformar JSON bruto do Redis em modelo de domínio tipado (EntitySpec).
 * Estrutura do read model:
 * {
 *   "schema": {
 *     "entities": {
 *       "atendimento": {
 *         "name": "atendimento",
 *         "_conf": {
 *           "accessControl": { "read": [...], "write": [...] },
 *           "dbType": "sql",
 *           "comment": "...",
 *           "type": "entity"
 *         },
 *         "attributes": {
 *           "id": { "sqlType": 4, "nullable": false, "unique": true, ... },
 *           "aggregateid": { "sqlType": 12, "nullable": false, "unique": true, ... },
 *           ...
 *         },
 *         "associations": {},
 *         "components": {}
 *       }
 *     }
 *   }
 * }
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReadModelParser {

	/**
	 * Parseia o read model para EntitySpec.
	 *
	 * @param readModelJson JSON do read model (carregado do Redis)
	 * @param entityName Nome da entidade a ser parseada (ex: "atendimento")
	 * @return EntitySpec populada com todos os dados do read model
	 * @throws RuntimeException se houver erro no parsing
	 */
	public EntitySpec parse(JsonNode readModelJson, String entityName) {
		log.debug("Iniciando parsing do read model para entidade: {}", entityName);

		try {
			// 1. Navegar até schema.entities.{entityName}
			JsonNode schemaNode = readModelJson.get("schema");
			if (schemaNode == null) {
				throw new RuntimeException("Nó 'schema' não encontrado no read model");
			}

			JsonNode entitiesNode = schemaNode.get("entities");
			if (entitiesNode == null || !entitiesNode.isObject()) {
				throw new RuntimeException("Nó 'entities' não encontrado ou não é um objeto");
			}

			JsonNode entityNode = entitiesNode.get(entityName);
			if (entityNode == null) {
				throw new RuntimeException("Entidade não encontrada: " + entityName);
			}

			// 2. Criar EntitySpec e popular
			EntitySpec entitySpec = EntitySpec.builder()
					.name(entityName)
					.build();

			// 3. Parsear _conf (configuração da entidade)
			parseConfiguration(entityNode, entitySpec);

			// 4. Parsear attributes
			JsonNode attributesNode = entityNode.get("attributes");
			if (attributesNode != null && attributesNode.isObject()) {
				parseAttributes(attributesNode, entitySpec);
			} else {
				log.warn("Nó 'attributes' não encontrado ou não é um objeto para entidade: {}", entityName);
			}

			log.info("Read model parseado com sucesso: entidade={}, atributos={}",
					entityName, entitySpec.getAttributes().size());

			return entitySpec;

		} catch (Exception e) {
			log.error("Erro ao parsear read model: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao parsear read model: " + e.getMessage(), e);
		}
	}

	/**
	 * Parseia a seção "_conf" da entidade (accessControl, dbType, comment).
	 */
	private void parseConfiguration(JsonNode entityNode, EntitySpec entitySpec) {
		JsonNode confNode = entityNode.get("_conf");
		if (confNode == null) {
			log.warn("Nó '_conf' não encontrado para entidade: {}", entitySpec.getName());
			return;
		}

		// dbType
		JsonNode dbTypeNode = confNode.get("dbType");
		if (dbTypeNode != null && dbTypeNode.isTextual()) {
			entitySpec.setDbType(dbTypeNode.asText());
		}

		// comment
		JsonNode commentNode = confNode.get("comment");
		if (commentNode != null && commentNode.isTextual()) {
			entitySpec.setComment(commentNode.asText());
		}

		// accessControl (read/write roles)
		JsonNode accessControlNode = confNode.get("accessControl");
		if (accessControlNode != null && accessControlNode.isObject()) {
			// read roles
			JsonNode readNode = accessControlNode.get("read");
			if (readNode != null && readNode.isArray()) {
				entitySpec.setReadRoles(parseStringArray(readNode));
			}

			// write roles
			JsonNode writeNode = accessControlNode.get("write");
			if (writeNode != null && writeNode.isArray()) {
				entitySpec.setWriteRoles(parseStringArray(writeNode));
			}
		}

		log.debug("Configuração parseada: dbType={}, comment={}, readRoles={}, writeRoles={}",
				entitySpec.getDbType(), entitySpec.getComment(),
				entitySpec.getReadRoles(), entitySpec.getWriteRoles());
	}

	/**
	 * Parseia todos os atributos da entidade.
	 */
	private void parseAttributes(JsonNode attributesNode, EntitySpec entitySpec) {
		log.debug("Parseando atributos da entidade: {}", entitySpec.getName());

		Iterator<Map.Entry<String, JsonNode>> attributesIterator = attributesNode.fields();

		while (attributesIterator.hasNext()) {
			Map.Entry<String, JsonNode> entry = attributesIterator.next();
			String attrName = entry.getKey();
			JsonNode attrNode = entry.getValue();

			log.debug("Parseando atributo: {}", attrName);
			EntityAttributeSpec attrSpec = parseAttribute(attrName, attrNode);
			entitySpec.addAttribute(attrSpec);
		}
	}

	/**
	 * Parseia um atributo individual da entidade.
	 */
	private EntityAttributeSpec parseAttribute(String name, JsonNode attrNode) {
		EntityAttributeSpec.EntityAttributeSpecBuilder builder = EntityAttributeSpec.builder()
				.name(name);

		// type (Java type: String, Integer, Timestamp, Json, etc.)
		JsonNode typeNode = attrNode.get("type");
		if (typeNode != null && typeNode.isTextual()) {
			builder.type(typeNode.asText());
		}

		// sqlType (JDBC type: 4=INTEGER, 12=VARCHAR, 93=TIMESTAMP, 1111=JSON)
		JsonNode sqlTypeNode = attrNode.get("sqlType");
		if (sqlTypeNode != null && sqlTypeNode.isNumber()) {
			builder.sqlType(sqlTypeNode.asInt());
		}

		// nullable
		JsonNode nullableNode = attrNode.get("nullable");
		if (nullableNode != null && nullableNode.isBoolean()) {
			builder.nullable(nullableNode.asBoolean());
		}

		// unique
		JsonNode uniqueNode = attrNode.get("unique");
		if (uniqueNode != null && uniqueNode.isBoolean()) {
			builder.unique(uniqueNode.asBoolean());
		}

		// length (apenas para String/VARCHAR)
		JsonNode lengthNode = attrNode.get("length");
		if (lengthNode != null && lengthNode.isNumber()) {
			builder.length(lengthNode.asInt());
		}

		// default value
		JsonNode defaultNode = attrNode.get("default");
		if (defaultNode != null) {
			// Converter para Object apropriado baseado no tipo
			if (defaultNode.isNumber()) {
				builder.defaultValue(defaultNode.asInt());
			} else if (defaultNode.isBoolean()) {
				builder.defaultValue(defaultNode.asBoolean());
			} else if (defaultNode.isTextual()) {
				builder.defaultValue(defaultNode.asText());
			}
		}

		// comment
		JsonNode commentNode = attrNode.get("comment");
		if (commentNode != null && commentNode.isTextual()) {
			builder.comment(commentNode.asText());
		}

		// _metadata (atributos de controle da plataforma: logversion, loguser, logrole)
		JsonNode metadataNode = attrNode.get("_metadata");
		if (metadataNode != null && metadataNode.isBoolean() && metadataNode.asBoolean()) {
			builder.metadata(true);
		}

		return builder.build();
	}

	/**
	 * Parseia array de strings JSON.
	 */
	private List<String> parseStringArray(JsonNode arrayNode) {
		java.util.List<String> result = new java.util.ArrayList<>();
		if (arrayNode != null && arrayNode.isArray()) {
			for (JsonNode item : arrayNode) {
				if (item.isTextual()) {
					result.add(item.asText());
				}
			}
		}
		return result;
	}
}
