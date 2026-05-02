package com.yc.robot.core.validator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.spec.ValueObjectSpec;

import lombok.extern.slf4j.Slf4j;

/**
 * Valida payloads manuais fornecidos pelo usuário contra especificações CQRS.
 *
 * Validações:
 * 1. Atributos obrigatórios (nullable=false) estão presentes?
 * 2. Tipos corretos (String, Long, Integer, etc.)?
 * 3. Strings respeitam constraint 'length'?
 * 4. ValueObjects têm estrutura esperada?
 */
@Slf4j
@Component
public class PayloadValidator {

	/**
	 * Valida payload manual contra CommandSpec.
	 *
	 * @param payload Payload fornecido pelo usuário
	 * @param cmdSpec Especificação do comando
	 * @throws IllegalStateException se payload inválido
	 */
	public void validate(Map<String, Object> payload, CommandSpec cmdSpec) {
		log.info("Validando payload manual para comando '{}'", cmdSpec.getName());

		List<String> errors = new ArrayList<>();

		// 1. Validar atributos simples
		for (AttributeSpec attrSpec : cmdSpec.getAttributes().values()) {
			validateAttribute(payload, attrSpec, errors);
		}

		// 2. Validar valueObjects single
		for (ValueObjectSpec voSpec : cmdSpec.getSingleValueObjects().values()) {
			validateValueObject(payload, voSpec, errors);
		}

		// 3. Validar valueObjects multiple (arrays)
		for (ValueObjectSpec voSpec : cmdSpec.getMultipleValueObjects().values()) {
			validateValueObjectArray(payload, voSpec, errors);
		}

		// 4. Se houve erros, lançar exceção
		if (!errors.isEmpty()) {
			String errorMessage = String.format("Payload inválido para comando '%s':%n%s",
					cmdSpec.getName(), String.join("\n", errors));
			log.error(errorMessage);
			throw new IllegalStateException(errorMessage);
		}

		log.info("Payload manual validado com sucesso: {} campos", payload.size());
	}

	/**
	 * Valida um atributo simples.
	 */
	private void validateAttribute(Map<String, Object> payload, AttributeSpec attrSpec, List<String> errors) {
		String attrName = attrSpec.getName();
		Object value = payload.get(attrName);

		// Verificar se atributo obrigatório está presente
		if (!attrSpec.isNullable() && value == null) {
			errors.add(String.format("- Atributo obrigatório '%s' ausente", attrName));
			return;
		}

		// Se nullable e não fornecido, ok
		if (value == null) {
			return;
		}

		// Validar tipo
		String expectedType = attrSpec.getType();
		if (!isValidType(value, expectedType)) {
			errors.add(String.format("- Atributo '%s': tipo inválido (esperado: %s, recebido: %s)",
					attrName, expectedType, value.getClass().getSimpleName()));
		}

		// Validar length (apenas String)
		if ("String".equals(expectedType) && attrSpec.getLength() != null) {
			String stringValue = (String) value;
			if (stringValue.length() > attrSpec.getLength()) {
				errors.add(String.format("- Atributo '%s': string muito longa (%d > %d)",
						attrName, stringValue.length(), attrSpec.getLength()));
			}
		}
	}

	/**
	 * Valida um valueObject.
	 */
	private void validateValueObject(Map<String, Object> payload, ValueObjectSpec voSpec, List<String> errors) {
		String voName = voSpec.getName();
		Object value = payload.get(voName);

		// ValueObject pode ser null se todos atributos são nullable
		if (value == null) {
			// Verificar se há atributos obrigatórios
			boolean hasRequiredAttrs = voSpec.getAttributes().values().stream()
					.anyMatch(attr -> !attr.isNullable());

			if (hasRequiredAttrs) {
				errors.add(String.format("- ValueObject obrigatório '%s' ausente", voName));
			}
			return;
		}

		// ValueObject deve ser Map
		if (!(value instanceof Map)) {
			errors.add(String.format("- ValueObject '%s': esperado objeto (Map), recebido %s",
					voName, value.getClass().getSimpleName()));
			return;
		}

		@SuppressWarnings("unchecked")
		Map<String, Object> voData = (Map<String, Object>) value;

		// Validar atributos do valueObject
		for (AttributeSpec attrSpec : voSpec.getAttributes().values()) {
			validateAttributeInValueObject(voData, attrSpec, voName, errors);
		}
	}

	/**
	 * Valida array de valueObjects.
	 */
	private void validateValueObjectArray(Map<String, Object> payload, ValueObjectSpec voSpec, List<String> errors) {
		String voName = voSpec.getName();
		Object value = payload.get(voName);

		// Array pode ser null ou vazio
		if (value == null) {
			return;
		}

		// Deve ser List
		if (!(value instanceof List)) {
			errors.add(String.format("- ValueObject multiple '%s': esperado array (List), recebido %s",
					voName, value.getClass().getSimpleName()));
			return;
		}

		@SuppressWarnings("unchecked")
		List<Object> array = (List<Object>) value;

		// Validar cada elemento do array
		for (int i = 0; i < array.size(); i++) {
			Object element = array.get(i);

			if (!(element instanceof Map)) {
				errors.add(String.format("- ValueObject multiple '%s'[%d]: esperado objeto, recebido %s",
						voName, i, element.getClass().getSimpleName()));
				continue;
			}

			@SuppressWarnings("unchecked")
			Map<String, Object> voData = (Map<String, Object>) element;

			// Validar atributos do elemento
			for (AttributeSpec attrSpec : voSpec.getAttributes().values()) {
				validateAttributeInValueObject(voData, attrSpec, voName + "[" + i + "]", errors);
			}
		}
	}

	/**
	 * Valida atributo dentro de um valueObject.
	 */
	private void validateAttributeInValueObject(
			Map<String, Object> voData,
			AttributeSpec attrSpec,
			String voName,
			List<String> errors) {

		String attrName = attrSpec.getName();
		Object value = voData.get(attrName);

		// Verificar se atributo obrigatório está presente
		if (!attrSpec.isNullable() && value == null) {
			errors.add(String.format("- Atributo obrigatório '%s' ausente em '%s'", attrName, voName));
			return;
		}

		// Se nullable e não fornecido, ok
		if (value == null) {
			return;
		}

		// Validar tipo
		String expectedType = attrSpec.getType();
		if (!isValidType(value, expectedType)) {
			errors.add(String.format("- Atributo '%s.%s': tipo inválido (esperado: %s, recebido: %s)",
					voName, attrName, expectedType, value.getClass().getSimpleName()));
		}

		// Validar length (apenas String)
		if ("String".equals(expectedType) && attrSpec.getLength() != null) {
			String stringValue = (String) value;
			if (stringValue.length() > attrSpec.getLength()) {
				errors.add(String.format("- Atributo '%s.%s': string muito longa (%d > %d)",
						voName, attrName, stringValue.length(), attrSpec.getLength()));
			}
		}
	}

	/**
	 * Verifica se valor tem tipo correto.
	 */
	private boolean isValidType(Object value, String expectedType) {
		return switch (expectedType) {
			case "String" -> value instanceof String;
			case "Long" -> value instanceof Long || value instanceof Integer; // Integer pode ser convertido
			case "Integer" -> value instanceof Integer;
			case "Boolean" -> value instanceof Boolean;
			case "Float" -> value instanceof Float || value instanceof Double; // Double pode ser convertido
			case "Double" -> value instanceof Double;
			case "Date" -> value instanceof String; // Date é string ISO-8601
			case "Timestamp" -> value instanceof String; // Timestamp é string ISO-8601
			case "Text" -> value instanceof String;
			case "Json" -> value instanceof Map || value instanceof List; // Json pode ser Map ou List
			default -> {
				log.warn("Tipo desconhecido: {}", expectedType);
				yield true; // Aceitar tipo desconhecido (modo permissivo)
			}
		};
	}
}
