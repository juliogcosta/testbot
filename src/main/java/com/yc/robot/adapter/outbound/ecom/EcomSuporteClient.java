package com.yc.robot.adapter.outbound.ecom;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Cliente HTTP para comunicação com microserviço ecom.suporte.
 *
 * Faz proxy de requisições do exp-robot para ecom.suporte para operações CRUD
 * nas entidades: Cliente, Prestador, Servico, ServicodePrestador, Veiculo.
 */
@Slf4j
@Component
public class EcomSuporteClient {

	private final WebClient webClient;
	private final ObjectMapper objectMapper;

	public EcomSuporteClient(
			@Qualifier("ecomSuporteWebClient") WebClient webClient,
			ObjectMapper objectMapper) {

		this.webClient = webClient;
		this.objectMapper = objectMapper;

		log.info("EcomSuporteClient initialized with pre-configured WebClient (with HTTP tracking)");
	}

	/**
	 * Busca todas as entidades de um tipo específico.
	 *
	 * @param entityType Tipo da entidade (clientes, prestadores, servicos, servicodeprestador, veiculos)
	 * @param authToken Token JWT (Bearer)
	 * @param tenantId Tenant ID (header X-Tenant-Id)
	 * @return Lista de entidades como Map
	 */
	public List<Map<String, Object>> findAll(String entityType, String authToken, String tenantId) {
		log.debug("findAll: entityType={}, tenantId={}", entityType, tenantId);

		try {
			String response = webClient.get()
					.uri("/api/" + entityType)
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + authToken)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.onStatus(status -> status.is4xxClientError() || status.is5xxServerError(), clientResponse ->
							clientResponse.bodyToMono(String.class)
									.flatMap(errorBody -> {
										log.error("Error from ecom.suporte: status={}, body={}",
												clientResponse.statusCode(), errorBody);
										return Mono.error(new RuntimeException(
												"ecom.suporte error: " + clientResponse.statusCode() + " - " + errorBody));
									}))
					.bodyToMono(String.class)
					.block();

			// Parse JSON array to List<Map>
			return objectMapper.readValue(response, new TypeReference<List<Map<String, Object>>>() {});

		} catch (Exception e) {
			log.error("Failed to findAll: entityType={}", entityType, e);
			throw new RuntimeException("Failed to fetch entities from ecom.suporte: " + e.getMessage(), e);
		}
	}

	/**
	 * Busca entidades paginadas.
	 *
	 * @param entityType Tipo da entidade (clientes, prestadores, servicos, servicodeprestador, veiculos)
	 * @param authToken Token JWT (Bearer)
	 * @param tenantId Tenant ID (header X-Tenant-Id)
	 * @param page Número da página (0-indexed)
	 * @param size Tamanho da página
	 * @return Lista de entidades (conteúdo do campo "content" da resposta paginada)
	 */
	public List<Map<String, Object>> findAllPaginated(String entityType, String authToken,
			String tenantId, int page, int size) {

		log.debug("findAllPaginated: entityType={}, page={}, size={}, tenantId={}",
				entityType, page, size, tenantId);

		try {
			String response = webClient.get()
					.uri(uriBuilder -> uriBuilder
							.path("/api/" + entityType)
							.queryParam("page", page)
							.queryParam("size", size)
							.build())
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + authToken)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.onStatus(status -> status.is4xxClientError() || status.is5xxServerError(), clientResponse ->
							clientResponse.bodyToMono(String.class)
									.flatMap(errorBody -> {
										log.error("Error from ecom.suporte: status={}, body={}",
												clientResponse.statusCode(), errorBody);
										return Mono.error(new RuntimeException(
												"ecom.suporte error: " + clientResponse.statusCode() + " - " + errorBody));
									}))
					.bodyToMono(String.class)
					.block();

			// Parse resposta paginada Spring Page
			Map<String, Object> pageResponse = objectMapper.readValue(response,
					new TypeReference<Map<String, Object>>() {});

			// Extrair apenas campo "content" (lista de entidades)
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> content = (List<Map<String, Object>>) pageResponse.get("content");

			log.info("Entities fetched (paginated): entityType={}, page={}, size={}, returned={}",
					entityType, page, size, content != null ? content.size() : 0);

			return content;

		} catch (Exception e) {
			log.error("Failed to findAllPaginated: entityType={}, page={}, size={}",
					entityType, page, size, e);
			throw new RuntimeException("Failed to fetch paginated entities from ecom.suporte: " + e.getMessage(), e);
		}
	}

	/**
	 * Busca uma entidade por ID.
	 *
	 * @param entityType Tipo da entidade
	 * @param id ID da entidade
	 * @param authToken Token JWT
	 * @param tenantId Tenant ID
	 * @return Entidade como Map
	 */
	public Map<String, Object> findById(String entityType, String id, String authToken, String tenantId) {
		log.debug("findById: entityType={}, id={}, tenantId={}", entityType, id, tenantId);

		try {
			String response = webClient.get()
					.uri("/api/" + entityType + "/" + id)
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + authToken)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.onStatus(status -> status.is4xxClientError() || status.is5xxServerError(), clientResponse ->
							clientResponse.bodyToMono(String.class)
									.flatMap(errorBody -> {
										log.error("Error from ecom.suporte: status={}, body={}",
												clientResponse.statusCode(), errorBody);
										return Mono.error(new RuntimeException(
												"ecom.suporte error: " + clientResponse.statusCode() + " - " + errorBody));
									}))
					.bodyToMono(String.class)
					.block();

			// Parse JSON object to Map
			return objectMapper.readValue(response, new TypeReference<Map<String, Object>>() {});

		} catch (Exception e) {
			log.error("Failed to findById: entityType={}, id={}", entityType, id, e);
			throw new RuntimeException("Failed to fetch entity from ecom.suporte: " + e.getMessage(), e);
		}
	}

	/**
	 * Cria uma nova entidade.
	 *
	 * @param entityType Tipo da entidade
	 * @param entityData Dados da entidade (DTO)
	 * @param authToken Token JWT
	 * @param tenantId Tenant ID
	 * @return Entidade criada como Map
	 */
	public Map<String, Object> create(String entityType, Map<String, Object> entityData,
			String authToken, String tenantId) {
		log.debug("create: entityType={}, tenantId={}", entityType, tenantId);

		try {
			String response = webClient.post()
					.uri("/api/" + entityType)
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + authToken)
					.header("X-Tenant-Id", tenantId)
					.bodyValue(entityData)
					.retrieve()
					.onStatus(status -> status.is4xxClientError() || status.is5xxServerError(), clientResponse ->
							clientResponse.bodyToMono(String.class)
									.flatMap(errorBody -> {
										log.error("Error from ecom.suporte: status={}, body={}",
												clientResponse.statusCode(), errorBody);
										return Mono.error(new RuntimeException(
												"ecom.suporte error: " + clientResponse.statusCode() + " - " + errorBody));
									}))
					.bodyToMono(String.class)
					.block();

			// Parse JSON object to Map
			return objectMapper.readValue(response, new TypeReference<Map<String, Object>>() {});

		} catch (Exception e) {
			log.error("Failed to create: entityType={}", entityType, e);
			throw new RuntimeException("Failed to create entity in ecom.suporte: " + e.getMessage(), e);
		}
	}

	/**
	 * Deleta uma entidade por ID.
	 *
	 * @param entityType Tipo da entidade
	 * @param id ID da entidade
	 * @param authToken Token JWT
	 * @param tenantId Tenant ID
	 */
	public void delete(String entityType, String id, String authToken, String tenantId) {
		log.debug("delete: entityType={}, id={}, tenantId={}", entityType, id, tenantId);

		try {
			webClient.delete()
					.uri("/api/" + entityType + "/" + id)
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + authToken)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.onStatus(status -> status.is4xxClientError() || status.is5xxServerError(), clientResponse ->
							clientResponse.bodyToMono(String.class)
									.flatMap(errorBody -> {
										log.error("Error from ecom.suporte: status={}, body={}",
												clientResponse.statusCode(), errorBody);
										return Mono.error(new RuntimeException(
												"ecom.suporte error: " + clientResponse.statusCode() + " - " + errorBody));
									}))
					.bodyToMono(Void.class)
					.block();

			log.info("Entity deleted: entityType={}, id={}", entityType, id);

		} catch (Exception e) {
			log.error("Failed to delete: entityType={}, id={}", entityType, id, e);
			throw new RuntimeException("Failed to delete entity in ecom.suporte: " + e.getMessage(), e);
		}
	}
}
