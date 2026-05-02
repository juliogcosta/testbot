package com.yc.robot.adapter.outbound.persistence;

import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.yc.robot.config.ApplicationProperties;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Cliente para execução de comandos CQRS no persistence-crs (write model).
 *
 * Funcionalidades:
 * - Executa comandos CQRS de forma 100% GENÉRICA
 * - Endpoint: POST /cqrs/{boundedContext}/{aggregateName}/{commandName}
 * - Headers: Authorization (Bearer token), X-Tenant-Id, Content-Type
 * - Body: payload JSON (gerado ou manual)
 * - Captura aggregateId retornado (UUID)
 *
 * IMPORTANTE: Nenhum nome de entidade/comando hardcoded - tudo via parâmetros.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersistenceCrsClient {

	@Qualifier("persistenceCrsWebClient")
	private final WebClient persistenceCrsWebClient;

	private final ApplicationProperties properties;
	private final AuthService authService;

	/**
	 * Executa comando CQRS no persistence-crs.
	 *
	 * @param boundedContext Bounded context (ex: "assistencia", "vendas")
	 * @param aggregateName Nome do agregado (ex: "atendimento", "pedido")
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @param payload Payload JSON do comando
	 * @param tenantId Tenant ID
	 * @return Resposta do persistence-crs (contém aggregateId + dados do evento)
	 * @throws IllegalStateException se comando falhar
	 */
	@SuppressWarnings("unchecked")
	public Map<String, Object> executeCommand(
			String boundedContext,
			String aggregateName,
			String commandName,
			String payload,
			String tenantId) {

		log.info("Executando comando CQRS: {}.{}.{}", boundedContext, aggregateName, commandName);
		log.debug("Payload: {}", payload);

		// Construir URI: /cqrs/{boundedContext}/{aggregateName}/{commandName}
		String uri = String.format("/a/%s/%s", boundedContext, aggregateName);

		try {
			// Obter token (AuthService tem prioridade, fallback para application.yml)
			String token = getAuthToken();

			Mono<Map> responseMono = persistenceCrsWebClient
					.post()
					.uri(uri)
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.header("Content-Type", "application/json")
					.bodyValue(payload)
					.retrieve()
					.bodyToMono(Map.class);

			Map<String, Object> response = responseMono.block();

			if (response == null) {
				throw new IllegalStateException("Resposta vazia do persistence-crs");
			}

			log.info("Comando executado com sucesso: {}.{}.{}", boundedContext, aggregateName, commandName);
			log.debug("Resposta: aggregateId={}, status={}", response.get("aggregateId"), response.get("status"));

			return response;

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

	/**
	 * Executa comando CQRS e captura aggregateId retornado.
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @param payload Payload JSON
	 * @param tenantId Tenant ID
	 * @return aggregateId (UUID) retornado pelo persistence-crs
	 * @throws IllegalStateException se comando falhar ou aggregateId ausente
	 */
	public String executeCommandAndGetAggregateId(
			String boundedContext,
			String aggregateName,
			String commandName,
			String payload,
			String tenantId) {
		Map<String, Object> response = executeCommand(boundedContext, aggregateName, commandName, payload, tenantId);

		// Extrair aggregateId da resposta
		Object idObj = response.get("id");
		if (idObj == null) {
			log.error("Campo 'id' ausente na resposta: {}", response);
			throw new IllegalStateException(
					"Resposta do persistence-crs não contém 'id'. Resposta: " + response);
		}

		String id = idObj.toString();
		log.info("aggregateId capturado: {}", id);

		return id;
	}

	/**
	 * Valida se persistence-crs está acessível.
	 *
	 * @return true se acessível
	 */
	public boolean isHealthy() {
		try {
			log.debug("Verificando saúde do persistence-crs...");

			// Tenta fazer uma requisição simples (health check ou endpoint leve)
			// Nota: ajustar endpoint conforme API real do persistence-crs
			Mono<String> healthMono = persistenceCrsWebClient
					.get()
					.uri("/health")
					.retrieve()
					.bodyToMono(String.class);

			String response = healthMono.block();
			log.debug("persistence-crs health check: OK");
			return true;

		} catch (Exception e) {
			log.warn("persistence-crs não acessível: {}", e.getMessage());
			return false;
		}
	}

	/**
	 * Retorna URL base do persistence-crs (para logs/debug).
	 */
	public String getBaseUrl() {
		return properties.getPersistenceCrs().getBaseUrl();
	}

	/**
	 * Consulta estado atual de um agregado no persistence-crs (write model).
	 *
	 * Endpoint: GET /a/{boundedContext}/{aggregateName}/{aggregateId}
	 *
	 * @param boundedContext Bounded context (ex: "assistencia")
	 * @param aggregateName Nome do agregado (ex: "atendimento")
	 * @param aggregateId UUID do agregado
	 * @param tenantId Tenant ID
	 * @return Dados completos do agregado (estado atual no write model)
	 * @throws IllegalStateException se agregado não encontrado ou erro na consulta
	 */
	@SuppressWarnings("unchecked")
	public Map<String, Object> getAggregateById(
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

			Mono<Map> responseMono = persistenceCrsWebClient
					.get()
					.uri(uri)
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.header("Content-Type", "application/json")
					.retrieve()
					.bodyToMono(Map.class);

			Map<String, Object> response = responseMono.block();

			log.debug("Resposta do persistence-crs: {} (null? {})", response, response == null);

			if (response == null) {
				throw new IllegalStateException("Resposta vazia do persistence-crs ao consultar agregado");
			}

			if (response.isEmpty()) {
				log.warn("Resposta do persistence-crs está vazia (sem campos)");
			}

			log.info("Agregado consultado com sucesso: {}.{} (id={})", boundedContext, aggregateName, aggregateId);
			log.debug("Dados do agregado: {}", response);

			return response;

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

	/**
	 * Obtém token de autenticação para uso nas requisições.
	 *
	 * Prioridade:
	 * 1. Token do AuthService (se usuário fez login via /auth/login)
	 * 2. Token do application.yml (fallback)
	 *
	 * @return Token JWT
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
