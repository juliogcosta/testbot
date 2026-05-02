package com.yc.robot.core.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.yc.robot.adapter.outbound.persistence.PersistenceEntityClient;
import com.yc.robot.core.domain.entity.EntityDefinition;
import com.yc.robot.core.generator.DataGenerator;
import com.yc.robot.core.generator.EntityPayloadBuilder;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.repository.VirtualEntityRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class EntityOperationExecutor {

	private final EntitySchemaService schemaService;
	private final DataGenerator dataGenerator;
	private final EntityPayloadBuilder payloadBuilder;
	private final PersistenceEntityClient persistenceClient;
	private final VirtualEntityRepository virtualEntityRepository;

	public Map<String, Object> executeCreate(int virtualId, String entityName, GenerationContext context) {
		log.info("Executando CREATE para entidade '{}' (virtualId={})", entityName, virtualId);

		if (!schemaService.isLoaded()) {
			throw new IllegalStateException("Schema não carregado. Use POST /entities/schemas/load primeiro.");
		}

		EntityDefinition entityDef = schemaService.getEntityDefinition(entityName);
		if (entityDef == null) {
			throw new IllegalStateException("Entidade não encontrada: " + entityName);
		}

		Map<String, Object> entityData = dataGenerator.generateEntityData(entityDef, context);
		String payloadJson = payloadBuilder.buildCreatePayload(entityName, entityData);
		Long id = persistenceClient.executeCreate(payloadJson, context.getTenantId());
		virtualEntityRepository.registerMapping(virtualId, id);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("virtualId", virtualId);
		result.put("id", id);
		result.put("entityName", entityName);
		result.put("status", "SUCCESS");
		return result;
	}

	public Map<String, Object> executeUpdate(int virtualId, String entityName, Map<String, Object> updateData,
			GenerationContext context) {
		log.info("Executando UPDATE para entidade '{}' (virtualId={})", entityName, virtualId);

		if (!virtualEntityRepository.hasVirtualId(virtualId)) {
			throw new IllegalStateException("virtualId não existe: " + virtualId);
		}

		Long id = virtualEntityRepository.getEntityId(virtualId);
		String payloadJson = payloadBuilder.buildUpdatePayload(entityName, id, updateData);
		persistenceClient.executeUpdate(payloadJson, context.getTenantId());

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("virtualId", virtualId);
		result.put("id", id);
		result.put("entityName", entityName);
		result.put("status", "SUCCESS");
		return result;
	}

	public Map<String, Object> executeDelete(int virtualId, String entityName, GenerationContext context) {
		log.info("Executando DELETE para entidade '{}' (virtualId={})", entityName, virtualId);

		if (!virtualEntityRepository.hasVirtualId(virtualId)) {
			throw new IllegalStateException("virtualId não existe: " + virtualId);
		}

		Long id = virtualEntityRepository.getEntityId(virtualId);
		String payloadJson = payloadBuilder.buildDeletePayload(entityName, id);
		persistenceClient.executeDelete(payloadJson, context.getTenantId());

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("virtualId", virtualId);
		result.put("id", id);
		result.put("entityName", entityName);
		result.put("status", "SUCCESS");
		return result;
	}
}
