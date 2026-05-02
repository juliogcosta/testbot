package com.yc.robot.adapter.outbound.persistence;

import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.yc.robot.config.ApplicationProperties;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Cliente HTTP para operações em entidades convencionais (endpoint /e).
 *
 * Responsabilidades:
 * - Enviar requisições HTTP POST para /e
 * - Headers: Authorization, X-Tenant-Id, Content-Type
 * - Parsear resposta (extrair id gerado no CREATE)
 *
 * DIFERENÇA vs PersistenceCrsClient (agregados CQRS):
 * - Endpoint: /e (não /cqrs/{bc}/{agg}/{cmd})
 * - Response CREATE: retorna HTTP 201 + array JSON com entidade criada (incluindo id Long)
 * - Response UPDATE/DELETE: retorna HTTP 200 (sem body)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersistenceEntityClient {

	private final WebClient persistenceCrsWebClient;  // Reutiliza o mesmo WebClient de agregados CQRS
	private final AuthService authService;

	/**
	 * Executa operação CREATE (retorna id gerado).
	 *
	 * @param payloadJson Payload JSON (action: CREATE, data: [...])
	 * @param tenantId Tenant ID
	 * @return id (Long) da entidade criada
	 * @throws RuntimeException se falhar execução
	 */
	public Long executeCreate(String payloadJson, String tenantId) {
		log.info("Executando CREATE no persistence-crs (tenantId={})", tenantId);
		log.debug("Payload JSON:\n{}", payloadJson);

		try {
			// Obter token de autenticação via AuthService
			String token = getCurrentToken();

			// Enviar requisição POST /e
			String responseBody = persistenceCrsWebClient.post()
					.uri("/e")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.contentType(MediaType.APPLICATION_JSON)
					.bodyValue(payloadJson)
					.retrieve()
					.bodyToMono(String.class)
					.block();

			log.debug("Response body: {}", responseBody);

			// Parsear resposta para extrair id
			// Response format: [{"cliente": {"id": 1, "nome": "...", ...}}]
			JSONArray responseArray = new JSONArray(responseBody);
			if (responseArray.isEmpty()) {
				throw new RuntimeException("Response vazia do persistence-crs");
			}

			JSONObject firstObject = responseArray.getJSONObject(0);
			String entityName = firstObject.keys().next();
			JSONObject entityData = firstObject.getJSONObject(entityName);

			Long id = entityData.getLong("id");

			log.info("CREATE executado com sucesso: id={}", id);
			return id;

		} catch (Exception e) {
			log.error("Erro ao executar CREATE no persistence-crs: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao executar CREATE: " + e.getMessage(), e);
		}
	}

	/**
	 * Executa operação UPDATE.
	 *
	 * @param payloadJson Payload JSON (action: UPDATE, data: [...])
	 * @param tenantId Tenant ID
	 * @throws RuntimeException se falhar execução
	 */
	public void executeUpdate(String payloadJson, String tenantId) {
		log.info("Executando UPDATE no persistence-crs (tenantId={})", tenantId);
		log.debug("Payload JSON:\n{}", payloadJson);

		try {
			// Obter token de autenticação via AuthService
			String token = getCurrentToken();

			// Enviar requisição POST /e
			persistenceCrsWebClient.post()
					.uri("/e")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.contentType(MediaType.APPLICATION_JSON)
					.bodyValue(payloadJson)
					.retrieve()
					.bodyToMono(Void.class)
					.block();

			log.info("UPDATE executado com sucesso");

		} catch (Exception e) {
			log.error("Erro ao executar UPDATE no persistence-crs: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao executar UPDATE: " + e.getMessage(), e);
		}
	}

	/**
	 * Executa operação DELETE.
	 *
	 * @param payloadJson Payload JSON (action: DELETE, data: [...])
	 * @param tenantId Tenant ID
	 * @throws RuntimeException se falhar execução
	 */
	public void executeDelete(String payloadJson, String tenantId) {
		log.info("Executando DELETE no persistence-crs (tenantId={})", tenantId);
		log.debug("Payload JSON:\n{}", payloadJson);

		try {
			// Obter token de autenticação via AuthService
			String token = getCurrentToken();

			// Enviar requisição POST /e
			persistenceCrsWebClient.post()
					.uri("/e")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.contentType(MediaType.APPLICATION_JSON)
					.bodyValue(payloadJson)
					.retrieve()
					.bodyToMono(Void.class)
					.block();

			log.info("DELETE executado com sucesso");

		} catch (Exception e) {
			log.error("Erro ao executar DELETE no persistence-crs: {}", e.getMessage(), e);
			throw new RuntimeException("Falha ao executar DELETE: " + e.getMessage(), e);
		}
	}

	/**
	 * Obtém token de autenticação via AuthService.
	 *
	 * @return Token JWT
	 * @throws IllegalStateException se não autenticado
	 */
	private String getCurrentToken() {
		if (!authService.isAuthenticated()) {
			throw new IllegalStateException(
					"Usuário não autenticado. Faça login primeiro usando POST /auth/login");
		}
		return authService.getCurrentToken();
	}
}
