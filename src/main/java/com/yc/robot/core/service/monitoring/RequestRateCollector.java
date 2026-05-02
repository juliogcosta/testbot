package com.yc.robot.core.service.monitoring;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.monitoring.RequestRateSnapshot;

import lombok.extern.slf4j.Slf4j;

/**
 * Collector de taxa de requisições HTTP.
 *
 * Conta requisições enviadas pelo exp-robot e calcula taxa (req/min).
 * Mantém janela deslizante de 1 minuto para cálculo preciso.
 */
@Slf4j
@Component
public class RequestRateCollector {

	/**
	 * Contador de requisições por endpoint na janela atual.
	 *
	 * Key: endpoint (ex: "POST /api/persistence-crs/commands")
	 * Value: contador de requisições
	 */
	private final Map<String, AtomicInteger> requestCounters = new ConcurrentHashMap<>();

	/**
	 * Timestamp do início da janela atual (1 minuto).
	 */
	private volatile Instant windowStart = Instant.now();

	/**
	 * Total de requisições na janela atual.
	 */
	private final AtomicInteger totalRequests = new AtomicInteger(0);

	/**
	 * Taxa planejada de requisições (calculada do timeline).
	 * Setada externamente pelo ClusterMonitoringService.
	 */
	private volatile Double plannedRequestsPerMinute = 0.0;

	/**
	 * Registra uma requisição HTTP enviada.
	 *
	 * @param method Método HTTP (GET, POST, etc.)
	 * @param url URL completa
	 */
	public void recordRequest(String method, String url) {
		checkWindowRotation();

		// Extrair endpoint simplificado
		String endpoint = extractEndpoint(method, url);

		requestCounters.computeIfAbsent(endpoint, k -> new AtomicInteger(0)).incrementAndGet();
		totalRequests.incrementAndGet();

		log.trace("Requisição registrada: {} (total na janela: {})", endpoint, totalRequests.get());
	}

	/**
	 * Obtém snapshot da taxa de requisições.
	 *
	 * Calcula taxa real (req/min) baseada na janela atual.
	 *
	 * @return RequestRateSnapshot
	 */
	public RequestRateSnapshot getSnapshot() {
		checkWindowRotation();

		// Calcular taxa real (req/min)
		long windowDurationMs = java.time.Duration.between(windowStart, Instant.now()).toMillis();
		double actualRate = windowDurationMs > 0
				? (totalRequests.get() * 60000.0) / windowDurationMs
				: 0.0;

		// Copiar contadores por endpoint
		Map<String, Integer> requestsByEndpoint = new HashMap<>();
		requestCounters.forEach((endpoint, counter) -> {
			requestsByEndpoint.put(endpoint, counter.get());
		});

		return RequestRateSnapshot.builder()
				.plannedRequestsPerMinute(plannedRequestsPerMinute)
				.actualRequestsPerMinute(actualRate)
				.requestsByEndpoint(requestsByEndpoint)
				.build();
	}

	/**
	 * Define a taxa planejada de requisições (calculada do timeline).
	 *
	 * Chamado externamente pelo ClusterMonitoringService ao iniciar uma fase.
	 *
	 * @param planned Taxa planejada em requisições/minuto
	 */
	public void setPlannedRequestsPerMinute(double planned) {
		this.plannedRequestsPerMinute = planned;
		log.debug("Taxa planejada atualizada: {} req/min", planned);
	}

	/**
	 * Reseta contadores (chamado ao trocar de fase).
	 */
	public void reset() {
		requestCounters.clear();
		totalRequests.set(0);
		windowStart = Instant.now();
		log.debug("Contadores de requisições resetados");
	}

	/**
	 * Verifica se janela de 1 minuto expirou e faz rotação.
	 */
	private void checkWindowRotation() {
		long windowDurationMs = java.time.Duration.between(windowStart, Instant.now()).toMillis();

		// Rotacionar janela a cada 1 minuto
		if (windowDurationMs >= 60000) {
			log.debug("Rotacionando janela de requisições (total: {})", totalRequests.get());
			requestCounters.clear();
			totalRequests.set(0);
			windowStart = Instant.now();
		}
	}

	/**
	 * Extrai endpoint simplificado da URL.
	 *
	 * Exemplos:
	 * - "http://localhost:8052/api/persistence-crs/commands/solicitar" → "POST /api/persistence-crs/commands"
	 * - "http://localhost:8035/api/maestro/orchestrate" → "POST /api/maestro/orchestrate"
	 * - "http://localhost:8055/api/entities/cliente/123" → "GET /api/entities/{id}"
	 *
	 * @param method Método HTTP
	 * @param url URL completa
	 * @return Endpoint simplificado
	 */
	private String extractEndpoint(String method, String url) {
		try {
			// Remover protocolo e host
			String path = url.replaceFirst("^https?://[^/]+", "");

			// Simplificar IDs (substituir UUIDs e números por {id})
			path = path.replaceAll("/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", "/{id}");
			path = path.replaceAll("/\\d+", "/{id}");

			// Truncar após 4 segmentos (evitar caminhos muito longos)
			String[] segments = path.split("/");
			if (segments.length > 5) {
				StringBuilder sb = new StringBuilder();
				for (int i = 0; i < Math.min(5, segments.length); i++) {
					if (i > 0 || !segments[i].isEmpty()) {
						sb.append("/").append(segments[i]);
					}
				}
				path = sb.toString();
			}

			return method + " " + path;

		} catch (Exception e) {
			log.warn("Erro ao extrair endpoint de URL: {} - {}", url, e.getMessage());
			return method + " /unknown";
		}
	}
}
