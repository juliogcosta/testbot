package com.yc.robot.core.validator;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.repository.VirtualAggregateRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Valida transições de estado de agregados.
 *
 * Verifica se comando pode ser executado baseado no estado atual do agregado:
 * - Recebe estado atual do agregado (já buscado pelo CommandExecutor)
 * - Valida se currentStatus está em cmdSpec.getFromState()
 * - Se validação falhar, lança exceção com mensagem clara
 *
 * IMPORTANTE: 100% GENÉRICO - funciona com qualquer agregado/bounded context.
 * NÃO busca estado (responsabilidade do EventualConsistencyValidator).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StateValidator {

	private final VirtualAggregateRepository virtualAggregateRepository;

	/**
	 * Valida transição de estado antes de executar comando.
	 *
	 * IMPORTANTE: NÃO busca estado (já foi buscado e validado por EventualConsistencyValidator).
	 * Apenas valida lógica de transição (fromState → comando → endState).
	 *
	 * @param cmdSpec Especificação do comando
	 * @param currentAggregateState Estado atual do agregado (do write model)
	 * @throws IllegalStateException se transição inválida
	 */
	public void validateTransition(
			CommandSpec cmdSpec,
			Map<String, Object> currentAggregateState) {

		log.info("Validando transição para comando '{}'", cmdSpec.getName());

		// 1. Verificar se estado foi fornecido
		if (currentAggregateState == null || currentAggregateState.isEmpty()) {
			throw new IllegalStateException(
					"Estado atual do agregado não fornecido para validação de transição");
		}

		// 2. Obter status atual do agregado
		String currentStatus = (String) currentAggregateState.get("status");
		if (currentStatus == null) {
			throw new IllegalStateException(
					"Campo 'status' não encontrado no estado atual do agregado");
		}

		log.debug("Estado atual do agregado: {}", currentStatus);

		// 3. Validar transição
		List<String> allowedFromStates = cmdSpec.getFromState();

		// Se fromState está vazio, comando pode ser executado em qualquer estado
		if (allowedFromStates == null || allowedFromStates.isEmpty()) {
			log.debug("Comando '{}' não tem restrições de fromState - transição permitida", cmdSpec.getName());
			return;
		}

		// Verificar se currentStatus está em allowedFromStates (case-insensitive)
		boolean isValidTransition = allowedFromStates.stream()
				.anyMatch(allowedState -> allowedState.equalsIgnoreCase(currentStatus));

		if (!isValidTransition) {
			throw new IllegalStateException(
					String.format(
							"Transição inválida: comando '%s' não pode ser executado no estado '%s'. Estados permitidos: %s",
							cmdSpec.getName(), currentStatus, allowedFromStates));
		}

		log.info("Transição válida: {} → {} → {}", currentStatus, cmdSpec.getName(), cmdSpec.getEndState());
	}

	/**
	 * Valida se comando é de criação (não requer aggregateId existente).
	 *
	 * Comandos de criação têm fromState vazio ou nulo.
	 *
	 * @param cmdSpec Especificação do comando
	 * @return true se é comando de criação
	 */
	public boolean isCreationCommand(CommandSpec cmdSpec) {
		List<String> fromState = cmdSpec.getFromState();
		boolean isCreation = fromState == null || fromState.isEmpty();
		log.debug("Comando '{}' é de criação? {}", cmdSpec.getName(), isCreation);
		return isCreation;
	}

	/**
	 * Valida se virtualId existe (tem aggregateId associado).
	 *
	 * @param virtualId ID virtual do agregado
	 * @return true se existe
	 */
	public boolean hasVirtualId(int virtualId) {
		return virtualAggregateRepository.hasVirtualId(virtualId);
	}
}
