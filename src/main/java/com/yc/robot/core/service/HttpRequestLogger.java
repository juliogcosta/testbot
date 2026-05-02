package com.yc.robot.core.service;

import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Logger dedicado para exibir CADA requisição HTTP feita pelo sistema.
 *
 * Responsabilidades:
 * - Manter contador global thread-safe de requisições HTTP
 * - Logar cada requisição em formato legível e visível
 * - Mostrar destino completo (URL), método HTTP, e tipo de serviço
 *
 * Exemplo de log:
 * [HTTP-REQ #1] POST http://localhost:8010/ua/sign-in [AUTH] (auth token)
 * [HTTP-REQ #2] POST http://localhost:8055/ [PERSISTENCE-Q] (query: cliente)
 * [HTTP-REQ #3] POST http://localhost:8052/cqrs/assistencia/atendimento/solicitar [PERSISTENCE-CRS]
 *
 * IMPORTANTE:
 * - Integrado ao HttpRequestTrackerFilter
 * - Thread-safe via AtomicLong
 * - Logs em nível INFO para máxima visibilidade
 *
 * CICLO 10 (Enhancement): Rastreamento Request-by-Request
 */
@Slf4j
@Component
public class HttpRequestLogger {

	/**
	 * Contador global de requisições HTTP (thread-safe).
	 * Incrementa a cada requisição feita.
	 */
	private final AtomicLong requestCounter = new AtomicLong(0);

	/**
	 * Loga uma requisição HTTP sendo enviada.
	 *
	 * @param method     Método HTTP (GET, POST, PUT, etc.)
	 * @param url        URL completa de destino
	 * @param serviceType Tipo de serviço (AUTH, PERSISTENCE-CRS, PERSISTENCE-Q, MAESTRO)
	 * @param description Descrição adicional (opcional)
	 */
	public void logRequest(String method, String url, String serviceType, String description) {
		long reqNumber = requestCounter.incrementAndGet();

		// Log principal (sempre visível)
		if (description != null && !description.isBlank()) {
			log.info("[HTTP-REQ #{}] {} {} [{}] ({})",
					reqNumber, method, url, serviceType, description);
		} else {
			log.info("[HTTP-REQ #{}] {} {} [{}]",
					reqNumber, method, url, serviceType);
		}
	}

	/**
	 * Loga uma resposta HTTP recebida.
	 *
	 * @param reqNumber  Número da requisição (mesmo que logRequest)
	 * @param statusCode Status HTTP retornado
	 * @param durationMs Duração da requisição em milissegundos
	 */
	public void logResponse(long reqNumber, int statusCode, long durationMs) {
		log.info("[HTTP-RES #{}] Status {} - {}ms", reqNumber, statusCode, durationMs);
	}

	/**
	 * Loga um erro na requisição HTTP.
	 *
	 * @param reqNumber Número da requisição
	 * @param error     Mensagem de erro
	 * @param durationMs Duração até falhar
	 */
	public void logError(long reqNumber, String error, long durationMs) {
		log.warn("[HTTP-ERR #{}] {} - {}ms", reqNumber, error, durationMs);
	}

	/**
	 * Retorna contagem total de requisições HTTP feitas desde o início da aplicação.
	 */
	public long getTotalRequests() {
		return requestCounter.get();
	}

	/**
	 * Reseta contador (útil para testes).
	 */
	public void reset() {
		requestCounter.set(0);
		log.info("[HTTP-REQ] Contador resetado para 0");
	}

	/**
	 * Retorna o próximo número de requisição SEM incrementar (peek).
	 */
	public long peekNextRequestNumber() {
		return requestCounter.get() + 1;
	}
}
