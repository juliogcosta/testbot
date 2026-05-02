package com.yc.robot.core.domain.spec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Especificação de um comando CQRS.
 *
 * Comandos representam intenções de mudança de estado no agregado.
 * Ex: "solicitar", "ajustar", "confirmar", "cancelar"
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommandSpec {

	/**
	 * Nome do comando (ex: "solicitar", "ajustar", "confirmar")
	 */
	private String name;

	/**
	 * Estado resultante após execução do comando (ex: "SOLICITADO", "AJUSTADO").
	 * Pode ser null para comandos que não mudam o estado principal.
	 */
	private String endState;

	/**
	 * Estados permitidos para executar o comando (fromState).
	 * Lista vazia significa que pode ser executado de qualquer estado.
	 */
	@Builder.Default
	private List<String> fromState = new ArrayList<>();

	/**
	 * Roles (perfis) autorizadas a executar o comando.
	 * Ex: ["MASTER", "ATENDENTE", "GERENTE"]
	 */
	@Builder.Default
	private List<String> roles = new ArrayList<>();

	/**
	 * Atributos simples do comando (Map: nome do atributo → especificação)
	 */
	@Builder.Default
	private Map<String, AttributeSpec> attributes = new HashMap<>();

	/**
	 * ValueObjects únicos (objetos, não arrays).
	 * Ex: "cliente", "veiculo", "endereco"
	 */
	@Builder.Default
	private Map<String, ValueObjectSpec> singleValueObjects = new HashMap<>();

	/**
	 * ValueObjects múltiplos (arrays de objetos).
	 * Ex: "items" (array de itens de serviço)
	 */
	@Builder.Default
	private Map<String, ValueObjectSpec> multipleValueObjects = new HashMap<>();

	/**
	 * Coordenação entre agregados (JSON bruto do write model).
	 * Mantido como Map genérico - pode ser vazio.
	 */
	@Builder.Default
	private Map<String, Object> coordination = new HashMap<>();

	/**
	 * Business rules (regras de negócio - JSON bruto do write model).
	 * Mantido como Map genérico - pode ser vazio.
	 */
	@Builder.Default
	private Map<String, Object> businessRules = new HashMap<>();

	/**
	 * Verifica se o comando pode ser executado a partir do estado atual.
	 *
	 * @param currentState Estado atual do agregado (pode ser null para agregados novos)
	 * @return true se o comando pode ser executado, false caso contrário
	 */
	public boolean canExecuteFromState(String currentState) {
		// Se fromState está vazio, pode executar de qualquer estado
		if (fromState == null || fromState.isEmpty()) {
			return true;
		}
		// Se currentState é null, só pode executar se fromState permite
		if (currentState == null) {
			return fromState.contains(null) || fromState.isEmpty();
		}
		// Verifica se currentState está na lista de fromState
		return fromState.contains(currentState);
	}

	/**
	 * Retorna todos os atributos (simples + valueObjects achatados).
	 *
	 * @return Lista de todos os AttributeSpec do comando
	 */
	public List<AttributeSpec> getAllAttributes() {
		List<AttributeSpec> allAttrs = new ArrayList<>(attributes.values());

		// Adicionar atributos de valueObjects únicos
		for (ValueObjectSpec vo : singleValueObjects.values()) {
			allAttrs.addAll(vo.getAttributes().values());
		}

		// Adicionar atributos de valueObjects múltiplos
		for (ValueObjectSpec vo : multipleValueObjects.values()) {
			allAttrs.addAll(vo.getAttributes().values());
		}

		return allAttrs;
	}

	/**
	 * Verifica se o comando possui valueObjects.
	 *
	 * @return true se há valueObjects (single ou multiple)
	 */
	public boolean hasValueObjects() {
		return !singleValueObjects.isEmpty() || !multipleValueObjects.isEmpty();
	}

	/**
	 * Verifica se o comando possui valueObjects múltiplos (arrays).
	 *
	 * @return true se há valueObjects do tipo multiple
	 */
	public boolean hasMultipleValueObjects() {
		return !multipleValueObjects.isEmpty();
	}

	/**
	 * Retorna lista de nomes de atributos simples.
	 *
	 * @return Lista de nomes (ex: ["tipodeocorrencia", "descricao"])
	 */
	public List<String> getAttributeNames() {
		return new ArrayList<>(attributes.keySet());
	}

	/**
	 * Retorna lista de nomes de valueObjects únicos.
	 *
	 * @return Lista de nomes (ex: ["cliente", "veiculo", "base"])
	 */
	public List<String> getSingleValueObjectNames() {
		return new ArrayList<>(singleValueObjects.keySet());
	}

	/**
	 * Retorna lista de nomes de valueObjects múltiplos.
	 *
	 * @return Lista de nomes (ex: ["items"])
	 */
	public List<String> getMultipleValueObjectNames() {
		return new ArrayList<>(multipleValueObjects.keySet());
	}

	/**
	 * Adiciona um atributo simples ao comando.
	 *
	 * @param attrSpec Especificação do atributo
	 */
	public void addAttribute(AttributeSpec attrSpec) {
		if (attrSpec != null && attrSpec.getName() != null) {
			attributes.put(attrSpec.getName(), attrSpec);
		}
	}

	/**
	 * Adiciona um valueObject único ao comando.
	 *
	 * @param voSpec Especificação do valueObject
	 */
	public void addSingleValueObject(ValueObjectSpec voSpec) {
		if (voSpec != null && voSpec.getName() != null) {
			singleValueObjects.put(voSpec.getName(), voSpec);
		}
	}

	/**
	 * Adiciona um valueObject múltiplo ao comando.
	 *
	 * @param voSpec Especificação do valueObject
	 */
	public void addMultipleValueObject(ValueObjectSpec voSpec) {
		if (voSpec != null && voSpec.getName() != null) {
			multipleValueObjects.put(voSpec.getName(), voSpec);
		}
	}

	/**
	 * Valida se a especificação do comando está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		if (name == null || name.isBlank()) {
			throw new IllegalStateException("CommandSpec.name não pode ser vazio");
		}
		// endState pode ser null para comandos que não mudam estado

		// Validar atributos simples
		for (AttributeSpec attr : attributes.values()) {
			try {
				attr.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar atributo do comando '" + name + "': " + e.getMessage(), e);
			}
		}

		// Validar valueObjects únicos
		for (ValueObjectSpec vo : singleValueObjects.values()) {
			try {
				vo.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar valueObject single do comando '" + name + "': " + e.getMessage(), e);
			}
		}

		// Validar valueObjects múltiplos
		for (ValueObjectSpec vo : multipleValueObjects.values()) {
			try {
				vo.validate();
			} catch (IllegalStateException e) {
				throw new IllegalStateException(
						"Erro ao validar valueObject multiple do comando '" + name + "': " + e.getMessage(), e);
			}
		}
	}
}
