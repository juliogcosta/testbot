package com.yc.robot.adapter.outbound.command.impl;

import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.adapter.outbound.command.CommandClient;
import com.yc.robot.core.domain.client.AggregateState;
import com.yc.robot.core.domain.client.CommandResponse;
import com.yc.robot.core.service.AuthService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Implementação de CommandClient para ecom.atendimento (write model específico).
 *
 * Características:
 * - ESPECÍFICO: Suporta apenas assistencia.atendimento
 * - Endpoints: POST/PUT /api/atendimento/{comando}
 * - Payload: JSON sem wrapper {"protocolo": "...", ...} (NÃO {"solicitar": {...}})
 * - Comandos transição: Requer apenas "aggregateId" (NÃO "id" + "status")
 *
 * API ecom.atendimento:
 * - solicitar: POST /api/atendimento/solicitar → {"id": "uuid"}
 * - ajustar: PUT /api/atendimento/ajustar (body: aggregateId + dados)
 * - confirmar: PUT /api/atendimento/confirmar (body: aggregateId)
 * - ocorrencia: PUT /api/atendimento/ocorrencia (body: aggregateId + ocorrencias)
 * - finalizar: PUT /api/atendimento/finalizar (body: aggregateId)
 * - cancelar: PUT /api/atendimento/cancelar (body: aggregateId)
 * - Consulta: GET /api/atendimento/{aggregateId} → {"aggregateId": "...", "version": N, "atendimento": {...}}
 *
 * Diferenças vs Persistence-CRS:
 * - Remove wrapper do comando do payload
 * - Renomeia "id" → "aggregateId" para comandos de transição
 * - Remove campo "status" do payload (ecom.atendimento não espera)
 * - Extrai status de response.atendimento.status (nested)
 */
@Slf4j
@Component
@Order(1) // Prioridade sobre PersistenceCrsCommandClient (genérico)
@ConditionalOnProperty(name = "robot.ecom-atendimento.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class EcomAtendimentoCommandClient implements CommandClient {

	@Qualifier("ecomAtendimentoWebClient")
	private final WebClient ecomAtendimentoWebClient;

	private final ObjectMapper objectMapper;
	private final AuthService authService;

	@Value("${robot.ecom-atendimento.base-url}")
	private String baseUrl;

	private static final String BOUNDED_CONTEXT = "assistencia";
	private static final String AGGREGATE_NAME = "atendimento";

	@Override
	public CommandResponse executeCommand(
			String boundedContext,
			String aggregateName,
			String commandName,
			String payloadJson,
			String tenantId) {

		log.info("Executando comando ecom.atendimento: {}.{}.{}", boundedContext, aggregateName, commandName);
		log.debug("Payload original: {}", payloadJson);

		// Mapear comando → endpoint e método HTTP
		String uri = "/api/atendimento/" + commandName;
		HttpMethod method = getHttpMethod(commandName);

		try {
			// Transformar payload: remover wrapper do comando
			String transformedPayload = transformPayload(commandName, payloadJson);
			log.debug("Payload transformado: {}", transformedPayload);

			String token = authService.getCurrentToken();
			if (token == null) {
				throw new IllegalStateException("Token de autenticação não disponível. Execute POST /auth/obtain-token primeiro.");
			}

			// Executar requisição
			@SuppressWarnings("unchecked")
			Mono<Map> responseMono = ecomAtendimentoWebClient
					.method(method)
					.uri(uri)
					.header("Content-Type", "application/json")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.bodyValue(transformedPayload)
					.retrieve()
					.bodyToMono(Map.class);

			@SuppressWarnings("unchecked")
			Map<String, Object> response = responseMono.block();

			log.info("Comando executado com sucesso: {}.{}.{}", boundedContext, aggregateName, commandName);

			// Normalizar resposta
			String aggregateId = extractAggregateIdFromResponse(response, commandName);
			Integer version = response != null && response.containsKey("version") ? (Integer) response.get("version") : null;

			log.debug("Resposta: aggregateId={}, version={}", aggregateId, version);

			return CommandResponse.builder()
					.aggregateId(aggregateId)
					.version(version)
					.rawResponse(response)
					.build();

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao executar comando {}: {} - {}",
					commandName, e.getStatusCode(), e.getResponseBodyAsString());

			throw new IllegalStateException(
					String.format("Falha ao executar comando %s: HTTP %d - %s",
							commandName, e.getStatusCode().value(), e.getResponseBodyAsString()),
					e);

		} catch (Exception e) {
			log.error("Erro ao executar comando {}: {}", commandName, e.getMessage(), e);

			throw new IllegalStateException(
					String.format("Falha ao executar comando %s: %s", commandName, e.getMessage()),
					e);
		}
	}

	@Override
	public AggregateState getAggregateById(
			String boundedContext,
			String aggregateName,
			String aggregateId,
			String tenantId) {

		log.info("Consultando agregado ecom.atendimento: {}", aggregateId);

		String uri = "/api/atendimento/" + aggregateId;

		try {
			String token = authService.getCurrentToken();
			if (token == null) {
				throw new IllegalStateException("Token de autenticação não disponível. Execute POST /auth/obtain-token primeiro.");
			}

			@SuppressWarnings("unchecked")
			Mono<Map> responseMono = ecomAtendimentoWebClient
					.get()
					.uri(uri)
					.header("Content-Type", "application/json")
					.header("Authorization", "Bearer " + token)
					.header("X-Tenant-Id", tenantId)
					.retrieve()
					.bodyToMono(Map.class);

			@SuppressWarnings("unchecked")
			Map<String, Object> response = responseMono.block();

			if (response == null) {
				throw new IllegalStateException("Resposta vazia do ecom.atendimento ao consultar agregado");
			}

			log.debug("Resposta do ecom.atendimento: {}", response);

			// Normalizar: extrair aggregateId, status, version de estrutura nested
			String extractedAggregateId = extractAggregateId(response);
			String status = extractStatus(response);
			Integer version = response.containsKey("version") ? (Integer) response.get("version") : null;

			// IMPORTANTE: Adicionar 'status' na raiz do rawData para compatibilidade com EventualConsistencyValidator
			// EventualConsistencyValidator compara campos via rawData.get("status")
			// No Modo A (ecom.atendimento), status está nested (response.atendimento.status)
			// Adicionamos na raiz para manter compatibilidade com Modo B (persistence-crs)
			if (status != null && !response.containsKey("status")) {
				response.put("status", status.toLowerCase());
				log.debug("Campo 'status' adicionado à raiz do rawData (lowercase) para compatibilidade: {}", status.toLowerCase());
			}

			log.info("Agregado consultado com sucesso: id={}, status={}, version={}", extractedAggregateId, status, version);

			return AggregateState.builder()
					.aggregateId(extractedAggregateId)
					.status(status != null ? status.toLowerCase() : null)
					.version(version)
					.rawData(response)
					.build();

		} catch (WebClientResponseException e) {
			log.error("Erro HTTP ao consultar agregado {}: {} - {}",
					aggregateId, e.getStatusCode(), e.getResponseBodyAsString());

			throw new IllegalStateException(
					String.format("Falha ao consultar agregado %s: HTTP %d - %s",
							aggregateId, e.getStatusCode().value(), e.getResponseBodyAsString()),
					e);

		} catch (Exception e) {
			log.error("Erro ao consultar agregado {}: {}", aggregateId, e.getMessage(), e);

			throw new IllegalStateException(
					String.format("Falha ao consultar agregado %s: %s", aggregateId, e.getMessage()),
					e);
		}
	}

	@Override
	public boolean supports(String boundedContext, String aggregateName) {
		boolean supported = BOUNDED_CONTEXT.equalsIgnoreCase(boundedContext) &&
				AGGREGATE_NAME.equalsIgnoreCase(aggregateName);

		log.debug("EcomAtendimentoCommandClient.supports({}, {}) = {}", boundedContext, aggregateName, supported);
		return supported;
	}

	@Override
	public String getBaseUrl() {
		return baseUrl;
	}

	@Override
	public boolean isHealthy() {
		try {
			log.debug("Verificando saúde do ecom.atendimento...");

			Mono<String> healthMono = ecomAtendimentoWebClient
					.get()
					.uri("/actuator/health")
					.retrieve()
					.bodyToMono(String.class);

			healthMono.block();
			log.debug("ecom.atendimento health check: OK");
			return true;

		} catch (Exception e) {
			log.warn("ecom.atendimento não acessível: {}", e.getMessage());
			return false;
		}
	}

	/**
	 * Determina método HTTP baseado no comando.
	 *
	 * - solicitar: POST (criação)
	 * - demais: PUT (transição)
	 */
	private HttpMethod getHttpMethod(String commandName) {
		return "solicitar".equalsIgnoreCase(commandName) ? HttpMethod.POST : HttpMethod.PUT;
	}

	/**
	 * Transforma payload removendo wrapper do comando e ajustando campos.
	 *
	 * Entrada: {"solicitar": {"protocolo": "P001", ...}}
	 * Saída: {"protocolo": "P001", ...}
	 *
	 * Ajustes para comandos de transição:
	 * - Renomear "id" → "aggregateId"
	 * - Remover campo "status" (ecom.atendimento não espera)
	 */
	@SuppressWarnings("unchecked")
	private String transformPayload(String commandName, String payloadJson) {
		try {
			Map<String, Object> wrapped = objectMapper.readValue(payloadJson, Map.class);

			// Extrair payload do wrapper do comando
			Object commandPayloadObj = wrapped.get(commandName);
			if (commandPayloadObj == null) {
				log.error("Payload não contém chave do comando '{}': {}", commandName, wrapped.keySet());
				throw new IllegalArgumentException(
						"Payload inválido: esperado wrapper '" + commandName + "', mas encontrado: " + wrapped.keySet());
			}

			Map<String, Object> commandPayload = (Map<String, Object>) commandPayloadObj;

			// CRÍTICO: Remover "_isReference" recursivamente de TODOS os níveis do payload
			// (ecom.atendimento não aceita este campo, causando UnrecognizedPropertyException)
			removeIsReferenceRecursively(commandPayload);
			log.debug("Campo '_isReference' removido recursivamente do payload");

			// Ajustar campos para comandos de transição
			if (!"solicitar".equalsIgnoreCase(commandName)) {
				// Renomear "id" → "aggregateId"
				if (commandPayload.containsKey("id")) {
					commandPayload.put("aggregateId", commandPayload.remove("id"));
					log.debug("Campo 'id' renomeado para 'aggregateId'");
				}

				// Remover "status" (ecom.atendimento não espera)
				if (commandPayload.remove("status") != null) {
					log.debug("Campo 'status' removido do payload");
				}
			}

			return objectMapper.writeValueAsString(commandPayload);

		} catch (JsonProcessingException e) {
			log.error("Erro ao transformar payload: {}", e.getMessage(), e);
			throw new IllegalStateException("Falha ao transformar payload JSON: " + e.getMessage(), e);
		}
	}

	/**
	 * Extrai aggregateId da resposta de comando.
	 *
	 * - Comando criação (solicitar): response.id
	 * - Comando transição: extrair do payload original ou response
	 */
	private String extractAggregateIdFromResponse(Map<String, Object> response, String commandName) {
		if (response == null) {
			return null;
		}

		// Comando criação: resposta contém {"id": "uuid"}
		if ("solicitar".equalsIgnoreCase(commandName)) {
			Object idObj = response.get("id");
			if (idObj != null) {
				return idObj.toString();
			}
		}

		// Comando transição: resposta pode ser vazia (200 OK sem body)
		// Neste caso, aggregateId já está no payload enviado (não precisamos extrair)
		log.debug("Comando de transição - aggregateId não retornado na resposta (OK)");
		return null;
	}

	/**
	 * Extrai aggregateId da consulta GET.
	 *
	 * ecom.atendimento retorna: {"aggregateId": "...", "version": N, "atendimento": {"id": "...", ...}}
	 */
	private String extractAggregateId(Map<String, Object> response) {
		// Tentar extrair de aggregateId (raiz)
		Object aggIdObj = response.get("aggregateId");
		if (aggIdObj != null) {
			return aggIdObj.toString();
		}

		// Fallback: tentar extrair de atendimento.id (nested)
		Object atendimentoObj = response.get("atendimento");
		if (atendimentoObj instanceof Map) {
			@SuppressWarnings("unchecked")
			Map<String, Object> atendimento = (Map<String, Object>) atendimentoObj;
			Object idObj = atendimento.get("id");
			if (idObj != null) {
				log.debug("aggregateId extraído de atendimento.id: {}", idObj);
				return idObj.toString();
			}
		}

		log.warn("aggregateId não encontrado em: {}", response.keySet());
		return null;
	}

	/**
	 * Extrai status da consulta GET.
	 *
	 * ecom.atendimento retorna status em: response.atendimento.status (nested)
	 */
	@SuppressWarnings("unchecked")
	private String extractStatus(Map<String, Object> response) {
		Object atendimentoObj = response.get("atendimento");
		if (atendimentoObj instanceof Map) {
			Map<String, Object> atendimento = (Map<String, Object>) atendimentoObj;
			Object statusObj = atendimento.get("status");
			if (statusObj != null) {
				return statusObj.toString();
			}
		}

		log.warn("Campo 'status' não encontrado em atendimento: {}", response.keySet());
		return null;
	}

	/**
	 * Remove campo "_isReference" recursivamente de TODOS os níveis do Map.
	 *
	 * CRÍTICO: Este método garante que "_isReference" NUNCA chegue ao ecom.atendimento,
	 * evitando UnrecognizedPropertyException durante desserialização.
	 *
	 * Similar ao método existente em MaestroClient (linhas 216-240).
	 *
	 * @param map Map a ser limpo (modificado in-place)
	 */
	@SuppressWarnings("unchecked")
	private void removeIsReferenceRecursively(Map<String, Object> map) {
		if (map == null) {
			return;
		}

		// Remover "_isReference" do nível atual
		map.remove("_isReference");

		// Processar recursivamente todos os valores
		for (Object value : map.values()) {
			if (value instanceof Map) {
				// Valor é um Map aninhado → chamar recursivamente
				removeIsReferenceRecursively((Map<String, Object>) value);
			} else if (value instanceof java.util.List) {
				// Valor é uma List → processar cada elemento
				java.util.List<?> list = (java.util.List<?>) value;
				for (Object item : list) {
					if (item instanceof Map) {
						removeIsReferenceRecursively((Map<String, Object>) item);
					}
				}
			}
		}
	}
}
