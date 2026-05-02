package com.yc.robot.adapter.outbound.auth;

import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.yc.robot.config.ApplicationProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Cliente HTTP para autenticação no serviço UA (User Authentication).
 *
 * Funcionalidades:
 * - Autentica usuário via POST /ua/sign-in
 * - Retorna accessToken JWT para uso em requisições subsequentes
 * - Endpoint: http://localhost:8010/ua/sign-in
 *
 * IMPORTANTE: 100% genérico - não depende de domínio específico.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthClient {

	@Qualifier("authWebClient")
	private final WebClient authWebClient;

	private final ApplicationProperties properties;

	/**
	 * Autentica usuário e retorna token JWT.
	 *
	 * @param username Nome de usuário
	 * @param password Senha
	 * @return Map com dados da autenticação (accessToken, username, roles, etc.)
	 * @throws IllegalStateException se autenticação falhar
	 */
	@SuppressWarnings("unchecked")
	public Map<String, Object> signIn(String username, String password) {
		log.info("Autenticando usuário: {}", username);

		try {
			// Construir payload
			Map<String, String> payload = Map.of(
					"username", username,
					"password", password);

			// Executar requisição
			Map<String, Object> response = authWebClient
					.post()
					.uri("/ua/sign-in")
					.header("Content-Type", "application/json")
					.header("X-Forger-Credential", properties.getAuth().getForgerCredential())
					.bodyValue(payload)
					.retrieve()
					.bodyToMono(Map.class)
					.block();

			if (response == null) {
				throw new IllegalStateException("Resposta vazia do serviço de autenticação");
			}

			// Validar presença do accessToken
			Object accessToken = response.get("accessToken");
			if (accessToken == null) {
				throw new IllegalStateException("Campo 'accessToken' ausente na resposta: " + response);
			}

			log.info("Usuário autenticado com sucesso: {} (roles: {})", username, response.get("roles"));
			return response;

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao autenticar usuário {}: {} - {}", username, e.getStatusCode(),
					e.getResponseBodyAsString());

			throw new IllegalStateException(
					String.format("Falha na autenticação: HTTP %d - %s",
							e.getStatusCode().value(), e.getResponseBodyAsString()),
					e);

		} catch (Exception e) {
			log.error("Erro ao autenticar usuário {}: {}", username, e.getMessage(), e);
			throw new IllegalStateException("Falha na autenticação: " + e.getMessage(), e);
		}
	}

	/**
	 * Autentica usuário e retorna apenas o accessToken.
	 *
	 * @param username Nome de usuário
	 * @param password Senha
	 * @return accessToken (JWT)
	 * @throws IllegalStateException se autenticação falhar
	 */
	public String signInAndGetToken(String username, String password) {
		Map<String, Object> response = signIn(username, password);
		return response.get("accessToken").toString();
	}

	/**
	 * Retorna URL base do serviço de autenticação (para logs/debug).
	 */
	public String getBaseUrl() {
		return properties.getAuth().getBaseUrl();
	}
}
