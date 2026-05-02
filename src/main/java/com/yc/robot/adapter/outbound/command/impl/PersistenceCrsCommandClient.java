package com.yc.robot.adapter.outbound.command.impl;

import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.yc.robot.adapter.outbound.command.CommandClient;
import com.yc.robot.config.ApplicationProperties;
import com.yc.robot.core.domain.client.AggregateState;
import com.yc.robot.core.domain.client.CommandResponse;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Implementação de CommandClient para persistence-crs (write model genérico).
 *
 * Características:
 * - 100% GENÉRICO: Funciona com qualquer bounded context e agregado
 * - Endpoint: POST /a/{boundedContext}/{aggregateName}
 * - Headers: Authorization (Bearer token), X-Tenant-Id
 * - Payload: JSON com wrapper do comando {"comandoName": {...}}
 *
 * API persistence-crs:
 * - Comandos criação: retorna {"id": "uuid", ...}
 * - Comandos transição: requer "id" + "status" no payload
 * - Consulta: GET /a/{boundedContext}/{aggregateName}/{aggregateId}
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersistenceCrsCommandClient implements CommandClient {

	@Qualifier("persistenceCrsWebClient")
	private final WebClient persistenceCrsWebClient;

	private final ApplicationProperties properties;
	private final AuthService authService;

	@Override
	public CommandResponse executeCommand(
			String boundedContext,
			String aggregateName,
			String commandName,
			String payloadJson,
			String tenantId) {

		log.info("Executando comando CQRS: {}.{}.{}", boundedContext, aggregateName, commandName);
		log.debug("Payload: {}", payloadJson);

		// Construir URI: /a/{boundedContext}/{aggregateName}
		String uri = String.format("/a/%s/%s", boundedContext, aggregateName);

		try {
			// Obter token (AuthService tem prioridade, fallback para application.yml)
			String token = getAuthToken();

			@SuppressWarnings("unchecked")
			Mono<Map> responseMono = persistenceCrsWebClient
					.post()
					.uri(uri)
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.header("Content-Type", "application/json")
					.bodyValue(payloadJson)
					.retrieve()
					.bodyToMono(Map.class);

			@SuppressWarnings("unchecked")
			Map<String, Object> response = responseMono.block();

			if (response == null) {
				throw new IllegalStateException("Resposta vazia do persistence-crs");
			}

			log.info("Comando executado com sucesso: {}.{}.{}", boundedContext, aggregateName, commandName);

			// Normalizar resposta: extrair aggregateId
			String aggregateId = extractAggregateId(response);
			Integer version = response.containsKey("version") ? (Integer) response.get("version") : null;

			log.debug("Resposta: aggregateId={}, version={}", aggregateId, version);

			return CommandResponse.builder()
					.aggregateId(aggregateId)
					.version(version)
					.rawResponse(response)
					.build();

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao executar comando {}.{}.{}: {} - {}",
					boundedContext, aggregateName, commandName, e.getStatusCode(), e.getResponseBodyAsString());

			throw new IllegalStateException(
					String.format("Falha ao executar comando %s.%s.%s: HTTP %d - %s",
							boundedContext, aggregateName, commandName, e.getStatusCode().value(),
							e.getResponseBodyAsString()),
					e);

		} catch (Exception e) {
			log.error("Erro ao executar comando {}.{}.{}: {}",
					boundedContext, aggregateName, commandName, e.getMessage(), e);

			throw new IllegalStateException(
					String.format("Falha ao executar comando %s.%s.%s: %s",
							boundedContext, aggregateName, commandName, e.getMessage()),
					e);
		}
	}

	@Override
	public AggregateState getAggregateById(
			String boundedContext,
			String aggregateName,
			String aggregateId,
			String tenantId) {

		log.info("Consultando agregado no persistence-crs: {}.{} (id={})", boundedContext, aggregateName, aggregateId);

		// Construir URI: GET /a/{boundedContext}/{aggregateName}/{aggregateId}
		String uri = String.format("/a/%s/%s/%s", boundedContext, aggregateName, aggregateId);

		try {
			// Obter token
			String token = getAuthToken();

			log.debug("GET {} - Headers: Authorization=Bearer ***, X-Tenant-Id={}", uri, tenantId);

			@SuppressWarnings("unchecked")
			Mono<Map> responseMono = persistenceCrsWebClient
					.get()
					.uri(uri)
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.header("Content-Type", "application/json")
					.retrieve()
					.bodyToMono(Map.class);

			@SuppressWarnings("unchecked")
			Map<String, Object> response = responseMono.block();

			log.debug("Resposta do persistence-crs: {} (null? {})", response, response == null);

			if (response == null) {
				throw new IllegalStateException("Resposta vazia do persistence-crs ao consultar agregado");
			}

			if (response.isEmpty()) {
				log.warn("Resposta do persistence-crs está vazia (sem campos)");
			}

			// Normalizar: extrair aggregateId, status, version
			String extractedAggregateId = extractAggregateId(response);
			String status = extractStatus(response);
			Integer version = response.containsKey("version") ? (Integer) response.get("version") : null;

			log.info("Agregado consultado com sucesso: {}.{} (id={})", boundedContext, aggregateName, aggregateId);
			log.debug("Dados do agregado: aggregateId={}, status={}, version={}", extractedAggregateId, status, version);

			return AggregateState.builder()
					.aggregateId(extractedAggregateId)
					.status(status)
					.version(version)
					.rawData(response)
					.build();

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao consultar agregado {}.{} (id={}): {} - {}",
					boundedContext, aggregateName, aggregateId, e.getStatusCode(), e.getResponseBodyAsString());

			throw new IllegalStateException(
					String.format("Falha ao consultar agregado %s.%s (id=%s): HTTP %d - %s",
							boundedContext, aggregateName, aggregateId, e.getStatusCode().value(),
							e.getResponseBodyAsString()),
					e);

		} catch (Exception e) {
			log.error("Erro ao consultar agregado {}.{} (id={}): {}",
					boundedContext, aggregateName, aggregateId, e.getMessage(), e);

			throw new IllegalStateException(
					String.format("Falha ao consultar agregado %s.%s (id=%s): %s",
							boundedContext, aggregateName, aggregateId, e.getMessage()),
					e);
		}
	}

	@Override
	public boolean supports(String boundedContext, String aggregateName) {
		// Persistence-CRS é genérico - suporta qualquer BC/agregado
		return true;
	}

	@Override
	public String getBaseUrl() {
		return properties.getPersistenceCrs().getBaseUrl();
	}

	@Override
	public boolean isHealthy() {
		try {
			log.debug("Verificando saúde do persistence-crs...");

			// Tenta fazer uma requisição simples (health check ou endpoint leve)
			Mono<String> healthMono = persistenceCrsWebClient
					.get()
					.uri("/health")
					.retrieve()
					.bodyToMono(String.class);

			healthMono.block();
			log.debug("persistence-crs health check: OK");
			return true;

		} catch (Exception e) {
			log.warn("persistence-crs não acessível: {}", e.getMessage());
			return false;
		}
	}

	/**
	 * Extrai aggregateId da resposta.
	 *
	 * Persistence-CRS retorna campo "id" (não "aggregateId").
	 */
	private String extractAggregateId(Map<String, Object> response) {
		Object idObj = response.get("id");
		if (idObj == null) {
			log.error("Campo 'id' ausente na resposta: {}", response.keySet());
			throw new IllegalStateException(
					"Resposta do persistence-crs não contém 'id'. Resposta: " + response);
		}
		return idObj.toString();
	}

	/**
	 * Extrai status da resposta.
	 *
	 * Persistence-CRS retorna campo "status" na raiz.
	 */
	private String extractStatus(Map<String, Object> response) {
		Object statusObj = response.get("status");
		if (statusObj == null) {
			log.warn("Campo 'status' ausente na resposta: {}", response.keySet());
			return null;
		}
		return statusObj.toString();
	}

	/**
	 * Obtém token de autenticação para uso nas requisições.
	 *
	 * Prioridade:
	 * 1. Token do AuthService (se usuário fez login via /auth/login)
	 * 2. Token do application.yml (fallback)
	 */
	private String getAuthToken() {
		// Tentar obter token do AuthService (usuário autenticado)
		String tokenFromAuthService = authService.getCurrentToken();

		if (tokenFromAuthService != null && !tokenFromAuthService.isBlank()) {
			log.debug("Usando token do AuthService (usuário autenticado: {})", authService.getCurrentUsername());
			return tokenFromAuthService;
		}

		// Fallback: token do application.yml
		String tokenFromConfig = properties.getAuth().getToken();
		log.debug("Usando token do application.yml (nenhum usuário autenticado)");
		return tokenFromConfig;
	}
}
