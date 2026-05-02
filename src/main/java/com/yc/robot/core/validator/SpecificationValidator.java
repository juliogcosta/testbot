package com.yc.robot.core.validator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.spec.EntityAttributeSpec;
import com.yc.robot.core.domain.spec.EntitySpec;

import lombok.extern.slf4j.Slf4j;

/**
 * Validador de consistência entre write model e read model.
 *
 * Valida que:
 * 1. Entidade read model tem atributo `aggregateid` (UUID do agregado no write model)
 * 2. Entidade read model tem atributo `status` (mapeia endState dos comandos)
 * 3. Para cada endState, existe timestamp correspondente (ex: SOLICITADO → solicitadoem)
 * 4. Todos os comandos têm endState válido
 * 5. Transições (fromState) referenciam estados existentes
 * 6. Roles dos comandos são consistentes
 * 7. Validação estrutural de AggregateSpecification, CommandSpec, EntitySpec
 *
 * Se houver inconsistências, lança IllegalStateException com descrição detalhada dos erros.
 */
@Slf4j
@Component
public class SpecificationValidator {

	/**
	 * Valida consistência completa entre write model e read model.
	 *
	 * @param aggSpec Especificação completa do agregado (write + read model)
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate(AggregateSpecification aggSpec) {
		log.debug("Iniciando validação de consistência para agregado: {}", aggSpec.getFullQualifiedName());

		List<String> errors = new ArrayList<>();

		// 1. Validação estrutural básica
		try {
			aggSpec.validate();
			log.debug("Validação estrutural de AggregateSpecification: OK");
		} catch (IllegalStateException e) {
			errors.add("Validação estrutural falhou: " + e.getMessage());
		}

		// 2. Validar existência de read model entity
		EntitySpec entitySpec = aggSpec.getReadModelEntity();
		if (entitySpec == null) {
			errors.add("Read model entity não encontrada");
			// Se não há entity, não podemos continuar validações
			throwIfErrors(errors, aggSpec);
			return;
		}

		// 3. Validar atributo 'aggregateid' (chave que liga write/read model)
		validateAggregateId(entitySpec, errors);

		// 4. Validar atributo 'status' (mapeia endState dos comandos)
		validateStatus(entitySpec, errors);

		// 5. Validar timestamps para cada endState
		validateTimestamps(aggSpec, entitySpec, errors);

		// 6. Validar que todos os comandos têm endState
		validateCommandsHaveEndState(aggSpec, errors);

		// 7. Validar transições (fromState referencia estados existentes)
		validateStateTransitions(aggSpec, errors);

		// 8. Validar roles dos comandos (não vazio)
		validateCommandRoles(aggSpec, errors);

		// Se houver erros, lançar exceção
		throwIfErrors(errors, aggSpec);

		log.info("Validação de consistência concluída com sucesso: {}", aggSpec.getFullQualifiedName());
	}

	/**
	 * Valida que entidade read model tem atributo 'aggregateid' (UUID do agregado).
	 * Este atributo é a chave que liga write model ao read model.
	 */
	private void validateAggregateId(EntitySpec entitySpec, List<String> errors) {
		if (!entitySpec.hasAttribute("aggregateid")) {
			errors.add("Entidade read model '" + entitySpec.getName()
					+ "' deve ter atributo 'aggregateid' (UUID do agregado no write model)");
			return;
		}

		EntityAttributeSpec aggregateid = entitySpec.getAttribute("aggregateid");

		// Validar que aggregateid é unique
		if (!aggregateid.isUnique()) {
			errors.add("Atributo 'aggregateid' deve ser unique na entidade '" + entitySpec.getName() + "'");
		}

		// Validar que aggregateid não é nullable
		if (aggregateid.isNullable()) {
			errors.add("Atributo 'aggregateid' não pode ser nullable na entidade '" + entitySpec.getName() + "'");
		}

		// Validar tipo (deve ser String/VARCHAR para UUID)
		if (!"String".equals(aggregateid.getType())) {
			errors.add("Atributo 'aggregateid' deve ser do tipo String (UUID) na entidade '" + entitySpec.getName()
					+ "', mas é: " + aggregateid.getType());
		}

		log.debug("Validação de 'aggregateid': OK");
	}

	/**
	 * Valida que entidade read model tem atributo 'status'.
	 * Este atributo mapeia o endState dos comandos CQRS.
	 */
	private void validateStatus(EntitySpec entitySpec, List<String> errors) {
		if (!entitySpec.hasAttribute("status")) {
			errors.add("Entidade read model '" + entitySpec.getName() + "' deve ter atributo 'status'");
			return;
		}

		EntityAttributeSpec status = entitySpec.getAttribute("status");

		// Validar tipo (deve ser String/VARCHAR)
		if (!"String".equals(status.getType())) {
			errors.add("Atributo 'status' deve ser do tipo String na entidade '" + entitySpec.getName() + "', mas é: "
					+ status.getType());
		}

		log.debug("Validação de 'status': OK");
	}

	/**
	 * Valida que para cada endState dos comandos, existe um atributo timestamp
	 * correspondente no read model.
	 *
	 * Ex: endState="SOLICITADO" → atributo "solicitadoem" (Timestamp)
	 */
	private void validateTimestamps(AggregateSpecification aggSpec, EntitySpec entitySpec, List<String> errors) {
		Set<String> allEndStates = aggSpec.getCommands().values().stream()
				.map(CommandSpec::getEndState)
				.filter(state -> state != null && !state.isBlank())
				.collect(Collectors.toSet());

		for (String endState : allEndStates) {
			// Converter endState para nome do atributo timestamp
			// Ex: SOLICITADO → solicitadoem, AJUSTADO → ajustadoem
			String timestampAttrName = endState.toLowerCase() + "em";

			if (!entitySpec.hasAttribute(timestampAttrName)) {
				errors.add("Falta atributo timestamp '" + timestampAttrName + "' para endState '" + endState
						+ "' na entidade '" + entitySpec.getName() + "'");
				continue;
			}

			EntityAttributeSpec timestampAttr = entitySpec.getAttribute(timestampAttrName);

			// Validar que é do tipo Timestamp
			if (!"Timestamp".equals(timestampAttr.getType())) {
				errors.add("Atributo '" + timestampAttrName + "' deve ser do tipo Timestamp, mas é: "
						+ timestampAttr.getType());
			}
		}

		log.debug("Validação de timestamps: OK (verificados {} estados)", allEndStates.size());
	}

	/**
	 * Valida que todos os comandos têm endState definido.
	 */
	private void validateCommandsHaveEndState(AggregateSpecification aggSpec, List<String> errors) {
		for (CommandSpec cmd : aggSpec.getCommands().values()) {
			if (cmd.getEndState() == null || cmd.getEndState().isBlank()) {
				errors.add("Comando '" + cmd.getName() + "' não tem endState definido");
			}
		}

		log.debug("Validação de endState dos comandos: OK");
	}

	/**
	 * Valida transições de estado (fromState deve referenciar estados existentes).
	 *
	 * - fromState vazio ([]) significa que o comando pode ser executado no estado inicial
	 * - Se fromState não vazio, todos os estados referenciados devem existir como endState
	 * de algum comando
	 */
	private void validateStateTransitions(AggregateSpecification aggSpec, List<String> errors) {
		// Coletar todos os endStates válidos
		Set<String> validStates = aggSpec.getCommands().values().stream()
				.map(CommandSpec::getEndState)
				.filter(state -> state != null && !state.isBlank())
				.collect(Collectors.toSet());

		for (CommandSpec cmd : aggSpec.getCommands().values()) {
			List<String> fromState = cmd.getFromState();

			if (fromState == null || fromState.isEmpty()) {
				// fromState vazio é válido (comando executável no estado inicial)
				continue;
			}

			// Validar que todos os fromState existem como endState de outros comandos
			for (String state : fromState) {
				if (!validStates.contains(state)) {
					errors.add("Comando '" + cmd.getName() + "' referencia fromState '" + state
							+ "' que não existe como endState de nenhum comando");
				}
			}
		}

		log.debug("Validação de transições de estado: OK");
	}

	/**
	 * Valida que comandos têm roles definidas (controle de acesso).
	 *
	 * Regra: Se roles estiver definido, não deve estar vazio.
	 * Se roles for null, assume que o comando é público (sem restrição).
	 */
	private void validateCommandRoles(AggregateSpecification aggSpec, List<String> errors) {
		for (CommandSpec cmd : aggSpec.getCommands().values()) {
			List<String> roles = cmd.getRoles();

			// Se roles está definido mas vazio, é um erro de configuração
			if (roles != null && roles.isEmpty()) {
				errors.add("Comando '" + cmd.getName()
						+ "' tem lista de roles vazia. Use null se não houver restrição de acesso.");
			}
		}

		log.debug("Validação de roles dos comandos: OK");
	}

	/**
	 * Lança exceção se houver erros acumulados.
	 */
	private void throwIfErrors(List<String> errors, AggregateSpecification aggSpec) {
		if (!errors.isEmpty()) {
			String errorMessage = String.format(
					"Validação de consistência falhou para agregado '%s' (%d erros):\n- %s",
					aggSpec.getFullQualifiedName(),
					errors.size(),
					String.join("\n- ", errors));

			log.error(errorMessage);
			throw new IllegalStateException(errorMessage);
		}
	}

	/**
	 * Valida apenas estrutura (sem comparação write/read model).
	 * Útil para validação rápida de specs carregadas.
	 *
	 * @param aggSpec Especificação do agregado
	 * @throws IllegalStateException se houver erros estruturais
	 */
	public void validateStructureOnly(AggregateSpecification aggSpec) {
		log.debug("Validando apenas estrutura do agregado: {}", aggSpec.getFullQualifiedName());

		try {
			aggSpec.validate();
			log.debug("Validação estrutural: OK");
		} catch (IllegalStateException e) {
			log.error("Validação estrutural falhou: {}", e.getMessage());
			throw e;
		}
	}

	/**
	 * Valida que um comando pode ser executado a partir de um estado atual.
	 *
	 * @param cmd          Especificação do comando
	 * @param currentState Estado atual do agregado (ex: "SOLICITADO")
	 * @return true se o comando pode ser executado
	 */
	public boolean canExecuteCommand(CommandSpec cmd, String currentState) {
		if (cmd == null) {
			return false;
		}

		List<String> fromState = cmd.getFromState();

		// fromState vazio/null → comando pode ser executado em qualquer estado (inicial)
		if (fromState == null || fromState.isEmpty()) {
			return currentState == null || currentState.isBlank();
		}

		// Verificar se currentState está na lista de fromState
		return fromState.contains(currentState);
	}

	/**
	 * Retorna lista de comandos que podem ser executados a partir de um estado atual.
	 *
	 * @param aggSpec      Especificação do agregado
	 * @param currentState Estado atual (ex: "SOLICITADO") ou null se inicial
	 * @return Lista de nomes de comandos executáveis
	 */
	public List<String> getExecutableCommands(AggregateSpecification aggSpec, String currentState) {
		return aggSpec.getCommands().values().stream()
				.filter(cmd -> canExecuteCommand(cmd, currentState))
				.map(CommandSpec::getName)
				.collect(Collectors.toList());
	}
}
