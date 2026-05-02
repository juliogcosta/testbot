package com.yc.robot.adapter.outbound.command;

import java.util.List;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Factory para seleção dinâmica de CommandClient baseado em bounded context e agregado.
 *
 * Estratégia de seleção:
 * - Itera sobre todas as implementações de CommandClient disponíveis
 * - Retorna o primeiro client que suporta o BC/agregado (via supports())
 * - Fallback: lança exceção se nenhum client suportar
 *
 * Ordem de prioridade (definida pela ordem de registro no Spring):
 * 1. Clientes específicos (ex: EcomAtendimentoCommandClient)
 * 2. Clientes genéricos (ex: PersistenceCrsCommandClient)
 *
 * IMPORTANTE: Para garantir prioridade de clientes específicos, use @Order ou @Primary.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommandClientFactory {

	private final List<CommandClient> clients;

	/**
	 * Seleciona CommandClient apropriado para o bounded context e agregado.
	 *
	 * @param boundedContext Bounded context (ex: "assistencia")
	 * @param aggregateName Nome do agregado (ex: "atendimento")
	 * @return CommandClient que suporta o BC/agregado
	 * @throws IllegalArgumentException se nenhum client suportar
	 */
	public CommandClient getClient(String boundedContext, String aggregateName) {
		log.debug("Selecionando CommandClient para {}.{}", boundedContext, aggregateName);
		log.debug("Clients disponíveis: {}", clients.size());

		for (CommandClient client : clients) {
			if (client.supports(boundedContext, aggregateName)) {
				log.info("CommandClient selecionado: {} (base URL: {})",
						client.getClass().getSimpleName(), client.getBaseUrl());
				return client;
			}
		}

		// Nenhum client suporta
		String availableClients = clients.stream()
				.map(c -> c.getClass().getSimpleName() + " (" + c.getBaseUrl() + ")")
				.reduce((a, b) -> a + ", " + b)
				.orElse("nenhum");

		throw new IllegalArgumentException(
				String.format("Nenhum CommandClient configurado para %s.%s. Clients disponíveis: %s",
						boundedContext, aggregateName, availableClients));
	}

	/**
	 * Lista todos os CommandClients disponíveis (para debug/admin).
	 */
	public List<CommandClient> getAllClients() {
		return clients;
	}
}
