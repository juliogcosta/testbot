package com.yc.robot.core.generator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.override.CommandAttributeOverride;
import com.yc.robot.core.domain.override.EntityAttributeOverride;
import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.spec.ValueObjectSpec;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.generator.strategy.DataGeneratorStrategy;
import com.yc.robot.core.repository.CommandAttributeOverrideRepository;
import com.yc.robot.core.repository.EntityAttributeOverrideRepository;
import com.yc.robot.core.resolver.CommandOverrideResolver;
import com.yc.robot.core.resolver.EntityReferenceResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Orquestrador de geração de dados para comandos CQRS e entidades convencionais.
 *
 * Responsabilidades:
 * - Gerar payload completo baseado em CommandSpec
 * - Delegar geração de atributos simples para strategies
 * - Resolver referências a entidades via EntityReferenceResolver
 * - Gerar valueObjects compostos (single/multiple)
 * - Respeitar dados manuais fornecidos pelo usuário
 * - Aplicar overrides de atributos (EntityAttributeOverrideRepository)
 *
 * IMPORTANTE: 100% genérico - não há código específico de domínio.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataGenerator {

	private final List<DataGeneratorStrategy> strategies;
	private final EntityReferenceResolver entityReferenceResolver;
	private final EntityAttributeOverrideRepository entityOverrideRepo;
	private final CommandAttributeOverrideRepository commandOverrideRepo;
	private final CommandOverrideResolver commandOverrideResolver;

	/**
	 * Gera payload completo para um comando.
	 *
	 * @param cmdSpec Especificação do comando
	 * @param context Contexto de geração
	 * @return Payload completo (Map representando JSON)
	 */
	public Map<String, Object> generatePayload(CommandSpec cmdSpec, GenerationContext context) {
		log.info("Gerando payload para comando '{}' (virtualId={})", cmdSpec.getName(), context.getVirtualId());

		Map<String, Object> payload = new LinkedHashMap<>();

		// Buscar command override (se disponível)
		CommandAttributeOverride commandOverride = null;
		Map<String, Object> resolvedOverrides = null;

		if (context.getOrgName() != null && context.getProjectName() != null &&
				context.getBoundedContext() != null && context.getAggregateName() != null) {
			commandOverride = commandOverrideRepo.getOverride(
					context.getTenantId(),
					context.getOrgName(),
					context.getProjectName(),
					context.getBoundedContext(),
					context.getAggregateName(),
					cmdSpec.getName());

			if (commandOverride != null) {
				log.info("Command override encontrado para '{}.{}.{}' com {} overrides",
						context.getBoundedContext(), context.getAggregateName(), cmdSpec.getName(),
						commandOverride.getOverrides().size());

				// Resolver referências dinâmicas (buscar do persistence-q se necessário)
				try {
					resolvedOverrides = commandOverrideResolver.resolveReferences(commandOverride);
					log.info("Referências resolvidas: {} valores prontos para uso", resolvedOverrides.size());
				} catch (Exception e) {
					log.error("Erro ao resolver referências do command override: {}", e.getMessage(), e);
					throw new IllegalStateException(
							"Falha ao resolver referências do command override: " + e.getMessage(), e);
				}
			}
		}

		// 1. Gerar atributos simples
		log.debug("Comando '{}' tem {} atributos simples: {}",
			cmdSpec.getName(),
			cmdSpec.getAttributes().size(),
			cmdSpec.getAttributes().keySet());

		for (AttributeSpec attrSpec : cmdSpec.getAttributes().values()) {
			String attrName = attrSpec.getName();

			// REGRA ESPECIAL PARA CAMPO "status":
			// - Comandos de CRIAÇÃO (fromState vazio/null): NÃO enviar status (pular)
			// - Comandos de TRANSIÇÃO (fromState não-vazio): REUTILIZAR status do estado atual
			// O campo "status" NUNCA deve ser gerado automaticamente
			if ("status".equalsIgnoreCase(attrName)) {
				boolean isCreationCommand = (cmdSpec.getFromState() == null || cmdSpec.getFromState().isEmpty());

				if (isCreationCommand) {
					// Comando de criação: NÃO enviar status
					log.debug("Campo 'status' omitido (comando de criação - fromState vazio)");
					continue; // Pular para próximo atributo
				} else {
					// Comando de transição: REUTILIZAR status do estado atual
					Object statusValue = tryReuseFromCurrentState(attrName, context);
					if (statusValue != null) {
						payload.put(attrName, statusValue);
						log.info("Campo 'status' reutilizado do estado atual: {}", statusValue);
					} else {
						log.warn("Campo 'status' não encontrado no estado atual (esperado para comando de transição)");
						// NÃO gerar - deixar sem enviar
					}
					continue; // Pular para próximo atributo (não aplicar lógica padrão)
				}
			}

			// Prioridade de valores para DEMAIS atributos (ordem decrescente):
			// 1. Valor manual fornecido no context
			// 2. Command override registrado via /commands/overrides
			// 3. Reutilizar do estado atual do agregado (se disponível)
			// 4. Geração automática

			// 1. Verificar se usuário forneceu valor manual
			if (context.hasUserProvidedData() && context.getUserProvidedValue(attrName) != null) {
				Object userValue = context.getUserProvidedValue(attrName);
				log.debug("Usando valor manual do context para '{}': {}", attrName, userValue);
				payload.put(attrName, userValue);

				// 2. Verificar se existe command override (já resolvido)
			} else if (resolvedOverrides != null && resolvedOverrides.containsKey(attrName)) {
				Object overrideValue = resolvedOverrides.get(attrName);
				log.info("Aplicando command override para '{}': {}", attrName, overrideValue);
				payload.put(attrName, overrideValue);

				// 3. Tentar reutilizar do estado atual do agregado
			} else {
				Object reusedValue = tryReuseFromCurrentState(attrName, context);
				if (reusedValue != null) {
					payload.put(attrName, reusedValue);

					// 4. Gerar automaticamente
				} else {
					Object value = generateAttribute(attrSpec, context);
					payload.put(attrName, value);
				}
			}
		}

		// 2. Gerar valueObjects single
		for (ValueObjectSpec voSpec : cmdSpec.getSingleValueObjects().values()) {
			String voName = voSpec.getName();

			// Prioridade de valores (ordem decrescente):
			// 1. Valor manual fornecido no context
			// 2. Command override registrado via /commands/overrides
			// 3. Reutilizar do estado atual do agregado (se disponível)
			// 4. Geração automática

			// 1. Verificar se usuário forneceu valor manual
			if (context.hasUserProvidedData() && context.getUserProvidedValue(voName) != null) {
				Object userValue = context.getUserProvidedValue(voName);
				log.debug("Usando valueObject manual do context para '{}': {}", voName, userValue);
				payload.put(voName, userValue);

				// 2. Verificar se existe command override (já resolvido)
			} else if (resolvedOverrides != null && resolvedOverrides.containsKey(voName)) {
				Object overrideValue = resolvedOverrides.get(voName);
				log.info("Aplicando command override para valueObject '{}': {}", voName, overrideValue);
				payload.put(voName, overrideValue);

				// 3. Tentar reutilizar do estado atual do agregado
			} else {
				Object reusedValue = tryReuseFromCurrentState(voName, context);
				if (reusedValue != null) {
					payload.put(voName, reusedValue);

					// 4. Gerar automaticamente
				} else {
					// Gerar valueObject (pode ser referência ou objeto composto)
					// Passa resolvedOverrides para aplicar overrides parciais (ex: cliente.docfiscal)
					Object value = generateValueObject(voSpec, context, resolvedOverrides);
					payload.put(voName, value);
				}
			}
		}

		// 3. Gerar valueObjects multiple (arrays)
		for (ValueObjectSpec voSpec : cmdSpec.getMultipleValueObjects().values()) {
			String voName = voSpec.getName();

			// Prioridade de valores (ordem decrescente):
			// 1. Valor manual fornecido no context
			// 2. Command override registrado via /commands/overrides
			// 3. Reutilizar do estado atual do agregado (se disponível)
			// 4. Geração automática

			// 1. Verificar se usuário forneceu valor manual
			if (context.hasUserProvidedData() && context.getUserProvidedValue(voName) != null) {
				Object userValue = context.getUserProvidedValue(voName);
				log.debug("Usando valueObject multiple manual do context para '{}': {}", voName, userValue);
				payload.put(voName, userValue);

				// 2. Verificar se existe command override (já resolvido)
			} else if (resolvedOverrides != null && resolvedOverrides.containsKey(voName)) {
				Object overrideValue = resolvedOverrides.get(voName);
				log.info("Aplicando command override para valueObject multiple '{}': {}", voName, overrideValue);
				payload.put(voName, overrideValue);

				// 3. Tentar reutilizar do estado atual do agregado
			} else {
				Object reusedValue = tryReuseFromCurrentState(voName, context);
				if (reusedValue != null) {
					payload.put(voName, reusedValue);

					// 4. Gerar array automaticamente
				} else {
					// Gerar array de valueObjects
					// Passa resolvedOverrides para aplicar overrides parciais em elementos do array
					List<Object> array = generateValueObjectArray(voSpec, context, resolvedOverrides);
					payload.put(voName, array);
				}
			}
		}

		log.info("Payload gerado com sucesso: {} campos", payload.size());
		return payload;
	}

	/**
	 * Tenta reutilizar valor do estado atual do agregado.
	 *
	 * @param fieldName Nome do campo (atributo ou valueObject)
	 * @param context Contexto de geração
	 * @return Valor do estado atual (ou null se não disponível)
	 */
	private Object tryReuseFromCurrentState(String fieldName, GenerationContext context) {
		if (context.getCurrentAggregateState() == null) {
			return null;
		}

		Map<String, Object> currentState = context.getCurrentAggregateState();
		if (currentState.containsKey(fieldName)) {
			Object value = currentState.get(fieldName);
			log.info("Reutilizando valor do estado atual para '{}': {}", fieldName, value);
			return value;
		}

		return null;
	}

	/**
	 * Gera valor para um atributo simples (delega para strategy apropriada).
	 *
	 * @param attrSpec Especificação do atributo
	 * @param context Contexto de geração
	 * @return Valor gerado
	 */
	private Object generateAttribute(AttributeSpec attrSpec, GenerationContext context) {
		log.debug("Gerando atributo: {} (tipo: {})", attrSpec.getName(), attrSpec.getType());

		DataGeneratorStrategy strategy = selectStrategy(attrSpec, context);
		if (strategy == null) {
			log.warn("Nenhuma strategy encontrada para tipo '{}'. Usando valor padrão.", attrSpec.getType());
			return getDefaultValue(attrSpec);
		}

		return strategy.generate(attrSpec, context);
	}

	/**
	 * Gera valueObject (single).
	 *
	 * Pode ser:
	 * - Referência a entidade (se tem atributo "id") → resolve via EntityReferenceResolver
	 * - Objeto composto comum → gera recursivamente
	 *
	 * @param voSpec Especificação do valueObject
	 * @param context Contexto de geração
	 * @param resolvedOverrides Overrides já resolvidos (pode ser null)
	 * @return Objeto gerado (Map)
	 */
	private Object generateValueObject(ValueObjectSpec voSpec, GenerationContext context,
			Map<String, Object> resolvedOverrides) {
		log.debug("Gerando valueObject: {} ({} atributos)", voSpec.getName(), voSpec.getAttributes().size());

		// Verificar se é referência a entidade
		if (entityReferenceResolver.isEntityReference(voSpec)) {
			log.info("ValueObject '{}' é referência a entidade - resolvendo...", voSpec.getName());
			return entityReferenceResolver.resolveEntityReference(voSpec.getName(), voSpec, context);
		}

		// Objeto composto comum - gerar recursivamente
		Map<String, Object> voData = new LinkedHashMap<>();
		String voName = voSpec.getName();

		for (AttributeSpec attrSpec : voSpec.getAttributes().values()) {
			String attrName = attrSpec.getName();
			String nestedPath = voName + "." + attrName; // ex: "cliente.docfiscal"

			// Verificar se existe override para atributo aninhado (ex: cliente.docfiscal)
			if (resolvedOverrides != null && resolvedOverrides.containsKey(nestedPath)) {
				Object overrideValue = resolvedOverrides.get(nestedPath);
				log.info("Aplicando command override para atributo aninhado '{}': {}", nestedPath, overrideValue);
				voData.put(attrName, overrideValue);
			} else {
				// Gerar automaticamente
				Object value = generateAttribute(attrSpec, context);
				voData.put(attrName, value);
			}
		}

		log.debug("ValueObject '{}' gerado: {} campos", voSpec.getName(), voData.size());
		return voData;
	}

	/**
	 * Gera array de valueObjects (multiple).
	 *
	 * @param voSpec Especificação do valueObject
	 * @param context Contexto de geração
	 * @param resolvedOverrides Overrides já resolvidos (pode ser null)
	 * @return Lista de objetos gerados
	 */
	private List<Object> generateValueObjectArray(ValueObjectSpec voSpec, GenerationContext context,
			Map<String, Object> resolvedOverrides) {
		log.debug("Gerando array de valueObjects: {}", voSpec.getName());

		// Determinar tamanho do array (2-3 elementos por padrão)
		int arraySize = context.isDeterministicMode() ? 2 : (int) (Math.random() * 2) + 2;

		List<Object> array = new ArrayList<>();
		for (int i = 0; i < arraySize; i++) {
			// Gerar cada elemento do array (passa resolvedOverrides para aplicar overrides parciais)
			Object element = generateValueObject(voSpec, context, resolvedOverrides);
			array.add(element);
		}

		log.debug("Array de valueObjects '{}' gerado: {} elementos", voSpec.getName(), array.size());
		return array;
	}

	/**
	 * Seleciona strategy apropriada para um tipo de atributo.
	 *
	 * @param attrSpec Especificação do atributo
	 * @param context Contexto de geração
	 * @return Strategy encontrada (ou null)
	 */
	private DataGeneratorStrategy selectStrategy(AttributeSpec attrSpec, GenerationContext context) {
		for (DataGeneratorStrategy strategy : strategies) {
			if (strategy.supports(attrSpec, context)) {
				log.debug("Strategy selecionada para '{}': {}", attrSpec.getType(), strategy.getClass().getSimpleName());
				return strategy;
			}
		}
		return null;
	}

	/**
	 * Retorna valor padrão para um tipo (fallback quando não há strategy).
	 *
	 * @param attrSpec Especificação do atributo
	 * @return Valor padrão
	 */
	private Object getDefaultValue(AttributeSpec attrSpec) {
		if (attrSpec.isNullable()) {
			return null;
		}

		// Valores padrão por tipo
		return switch (attrSpec.getType()) {
			case "String" -> "default_string";
			case "Long" -> 0L;
			case "Integer" -> 0;
			case "Boolean" -> false;
			case "Float" -> 0.0f;
			case "Double" -> 0.0;
			case "Date" -> "2000-01-01";
			case "Timestamp" -> "2000-01-01T00:00:00Z";
			case "Text" -> "default_text";
			case "Json" -> Map.of();
			default -> {
				log.warn("Tipo desconhecido '{}' - retornando null", attrSpec.getType());
				yield null;
			}
		};
	}

	// ==================== MÉTODOS PARA ENTIDADES CONVENCIONAIS ====================

	/**
	 * Gera dados para uma entidade convencional (não-CQRS).
	 *
	 * DIFERENÇA vs generatePayload():
	 * - Usa EntityDefinition (não CommandSpec)
	 * - Filtra atributos com _metadata: true (id, loguser, logversion, logrole)
	 * - Não gera valueObjects (entidades já têm atributos Json)
	 * - Aplica overrides de atributos (se registrados)
	 *
	 * @param entityDef Definição da entidade
	 * @param context Contexto de geração
	 * @return Dados da entidade (Map representando JSON)
	 */
	public Map<String, Object> generateEntityData(
			com.yc.robot.core.domain.entity.EntityDefinition entityDef,
			GenerationContext context) {

		log.info("Gerando dados para entidade '{}' (virtualId={})", entityDef.getName(), context.getVirtualId());

		Map<String, Object> entityData = new LinkedHashMap<>();

		// Gerar apenas atributos que devem ser gerados (filtrar _metadata: true)
		for (com.yc.robot.core.domain.entity.EntityAttribute attr : entityDef.getAttributes().values()) {
			if (!attr.shouldGenerate()) {
				log.debug("Ignorando atributo de metadado: {}", attr.getName());
				continue;
			}

			String attrName = attr.getName();

			// Prioridade de valores (ordem decrescente):
			// 1. Valor manual fornecido no context
			// 2. Override registrado via /entities/overrides
			// 3. Geração automática

			// 1. Verificar se usuário forneceu valor manual
			if (context.hasUserProvidedData() && context.getUserProvidedValue(attrName) != null) {
				Object userValue = context.getUserProvidedValue(attrName);
				log.debug("Usando valor manual do context para '{}': {}", attrName, userValue);
				entityData.put(attrName, userValue);

				// 2. Verificar se existe override registrado
			} else if (entityOverrideRepo.hasOverride(context.getTenantId(), entityDef.getName(), attrName)) {
				EntityAttributeOverride override = entityOverrideRepo.getOverride(context.getTenantId(),
						entityDef.getName(), attrName);
				log.info("Aplicando override para '{}': {}", attrName, override.getOverrideValue());
				entityData.put(attrName, override.getOverrideValue());

				// 3. Gerar automaticamente
			} else {
				Object value = generateEntityAttribute(attr, context);
				entityData.put(attrName, value);
			}
		}

		log.info("Dados da entidade '{}' gerados com sucesso: {} campos", entityDef.getName(), entityData.size());
		return entityData;
	}

	/**
	 * Gera valor para um atributo de entidade.
	 *
	 * @param attr Atributo da entidade
	 * @param context Contexto de geração
	 * @return Valor gerado
	 */
	private Object generateEntityAttribute(
			com.yc.robot.core.domain.entity.EntityAttribute attr,
			GenerationContext context) {

		log.debug("Gerando atributo de entidade: {} (tipo: {})", attr.getName(), attr.getType());

		// Criar AttributeSpec temporário para reutilizar strategies existentes
		AttributeSpec attrSpec = AttributeSpec.builder()
				.name(attr.getName())
				.type(attr.getType())
				.length(attr.getLength())
				.nullable(attr.isNullable())
				.build();

		// Delegar para método existente
		return generateAttribute(attrSpec, context);
	}
}
