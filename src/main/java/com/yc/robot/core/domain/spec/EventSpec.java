package com.yc.robot.core.domain.spec;

import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Especificação de um evento CQRS.
 *
 * Eventos são gerados após a execução bem-sucedida de comandos que mudam o estado do agregado.
 * Cada evento corresponde a um endState de comando.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventSpec {

	/**
	 * Tipo do evento (ex: "SOLICITADO", "AJUSTADO", "CONFIRMADO").
	 * Deve ser igual ao endState do comando correspondente.
	 */
	private String type;

	/**
	 * Nome do atributo de timestamp no read model que registra quando o evento ocorreu.
	 * Ex: "solicitadoem", "ajustadoem", "confirmadoem"
	 */
	private String whenAttribute;

	/**
	 * Lista de triggers de projeção (ex: ["persistence/c/e"]).
	 * Indica quais projeções devem ser atualizadas quando o evento ocorrer.
	 */
	@Builder.Default
	private List<String> triggerProjection = new ArrayList<>();

	/**
	 * Lista de triggers de domínio (eventos que disparam ações em outros agregados).
	 */
	@Builder.Default
	private List<DomainTrigger> triggerDomain = new ArrayList<>();

	/**
	 * Representa um trigger de domínio (evento que dispara ação em outro bounded context/agregado).
	 */
	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class DomainTrigger {
		/**
		 * Bounded context alvo
		 */
		private String boundedContext;

		/**
		 * Agregado alvo
		 */
		private String aggregate;

		/**
		 * Evento a ser disparado no agregado alvo
		 */
		private String event;

		/**
		 * Se o trigger está habilitado (true/false)
		 */
		private boolean enabled;
	}

	/**
	 * Valida se a especificação do evento está consistente.
	 *
	 * @throws IllegalStateException se houver inconsistências
	 */
	public void validate() {
		if (type == null || type.isBlank()) {
			throw new IllegalStateException("EventSpec.type não pode ser vazio");
		}
		if (whenAttribute == null || whenAttribute.isBlank()) {
			throw new IllegalStateException("EventSpec.whenAttribute não pode ser vazio para evento: " + type);
		}
	}
}
