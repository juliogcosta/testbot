package com.yc.robot.adapter.outbound.projection;

import java.util.List;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Factory para seleção dinâmica de ProjectionClient baseado em nome da entidade.
 *
 * Estratégia de seleção:
 * - Itera sobre todas as implementações de ProjectionClient disponíveis
 * - Retorna o primeiro client que suporta a entidade (via supports())
 * - Fallback: lança exceção se nenhum client suportar
 *
 * Ordem de prioridade (definida pela ordem de registro no Spring):
 * 1. Clientes específicos (ex: EcomAtendimentoProjectionClient)
 * 2. Clientes genéricos (ex: PersistenceQProjectionClient)
 *
 * IMPORTANTE: Para garantir prioridade de clientes específicos, use @Order ou @Primary.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectionClientFactory {

	private final List<ProjectionClient> clients;

	/**
	 * Seleciona ProjectionClient apropriado para a entidade.
	 *
	 * @param entityName Nome da entidade (ex: "atendimento", "cliente")
	 * @return ProjectionClient que suporta a entidade
	 * @throws IllegalArgumentException se nenhum client suportar
	 */
	public ProjectionClient getClient(String entityName) {
		log.debug("Selecionando ProjectionClient para entity={}", entityName);
		log.debug("Clients disponíveis: {}", clients.size());

		for (ProjectionClient client : clients) {
			if (client.supports(entityName)) {
				log.info("ProjectionClient selecionado: {} (base URL: {})",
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
				String.format("Nenhum ProjectionClient configurado para %s. Clients disponíveis: %s",
						entityName, availableClients));
	}

	/**
	 * Lista todos os ProjectionClients disponíveis (para debug/admin).
	 */
	public List<ProjectionClient> getAllClients() {
		return clients;
	}
}
