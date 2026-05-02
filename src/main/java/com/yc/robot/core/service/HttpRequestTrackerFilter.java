package com.yc.robot.core.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;

import com.yc.robot.core.domain.metrics.HttpRequestMetric;
import com.yc.robot.core.repository.HttpRequestMetricRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Interceptor WebClient para rastreamento automático de TODAS as requisições HTTP.
 *
 * Responsabilidades:
 * - Capturar timing (requestTime, responseTime, durationMs)
 * - Capturar resultado (httpStatusCode, resultType)
 * - Capturar contexto de execução via ExecutionContext (executionId, stepId, etc.)
 * - Detectar tipo de serviço pela URL (Maestro, CRS, Q, Auth)
 * - Persistir métricas no banco H2
 *
 * IMPORTANTE:
 * - Integrado automaticamente em RestClientConfig.createWebClient()
 * - Funciona de forma transparente (não invasivo)
 * - Tamanho de payload: NÃO implementado nesta versão (complexidade reativa)
 *
 * CICLO 10: Métricas HTTP Detalhadas
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HttpRequestTrackerFilter implements ExchangeFilterFunction {

	private final HttpRequestMetricRepository repository;
	private final HttpRequestLogger httpRequestLogger;
	private final java.util.Optional<ClusterMonitoringService> clusterMonitoringService;

	@Override
	public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
		Instant requestTime = Instant.now();
		String url = request.url().toString();
		String method = request.method().name();

		// Capturar contexto de execução (se disponível)
		ExecutionContext.Context ctx = ExecutionContext.get();

		// Detectar tipo de serviço pela URL
		String serviceType = detectServiceType(url);

		// === LOG VISÍVEL DE CADA REQUISIÇÃO ===
		String description = buildDescription(ctx, serviceType, url);
		long reqNumber = httpRequestLogger.peekNextRequestNumber();
		httpRequestLogger.logRequest(method, url, serviceType, description);

		// === REGISTRO NO CLUSTER MONITORING (CICLO 11) ===
		clusterMonitoringService.ifPresent(service -> {
			try {
				service.recordRequest(method, url);
			} catch (Exception e) {
				log.warn("Erro ao registrar requisição no ClusterMonitoringService: {}", e.getMessage());
			}
		});

		log.debug("=== HTTP REQUEST TRACKER ===");
		log.debug("URL: {} {}", method, url);
		log.debug("ServiceType: {}", serviceType);
		if (ctx != null) {
			log.debug("ExecutionContext: executionId={}, stepId={}, command={}",
					ctx.getExecutionId(), ctx.getStepId(), ctx.getCommandName());
		}

		return next.exchange(request)
				.doOnSuccess(response -> {
					try {
						Instant responseTime = Instant.now();
						long durationMs = Duration.between(requestTime, responseTime).toMillis();

						// === LOG VISÍVEL DA RESPOSTA ===
						httpRequestLogger.logResponse(reqNumber, response.statusCode().value(), durationMs);

						// Criar métrica
						HttpRequestMetric metric = createMetric(
								request, response, ctx, serviceType,
								requestTime, responseTime, durationMs, null
						);

						// Salvar no banco (sync - pode causar pequeno overhead)
						repository.save(metric);

						log.debug("HTTP Request Metric saved: {} {} - {}ms - status={}",
								method, url, durationMs, response.statusCode().value());

					} catch (Exception e) {
						log.error("Erro ao salvar HttpRequestMetric: {}", e.getMessage(), e);
						// Não propaga exceção para não quebrar requisição original
					}
				})
				.doOnError(throwable -> {
					try {
						Instant responseTime = Instant.now();
						long durationMs = Duration.between(requestTime, responseTime).toMillis();

						// === LOG VISÍVEL DO ERRO ===
						httpRequestLogger.logError(reqNumber, throwable.getMessage(), durationMs);

						// Criar métrica de erro
						HttpRequestMetric metric = createErrorMetric(
								request, throwable, ctx, serviceType,
								requestTime, responseTime, durationMs
						);

						repository.save(metric);

						log.warn("HTTP Request Metric saved (ERROR): {} {} - {}ms - error={}",
								method, url, durationMs, throwable.getMessage());

					} catch (Exception e) {
						log.error("Erro ao salvar HttpRequestMetric (error case): {}", e.getMessage(), e);
					}
				});
	}

	/**
	 * Cria métrica de requisição bem-sucedida.
	 */
	private HttpRequestMetric createMetric(
			ClientRequest request,
			ClientResponse response,
			ExecutionContext.Context ctx,
			String serviceType,
			Instant requestTime,
			Instant responseTime,
			long durationMs,
			String errorMessage) {

		return HttpRequestMetric.builder()
				// Rastreamento
				.executionId(ctx != null ? ctx.getExecutionId() : null)
				.stepId(ctx != null ? ctx.getStepId() : null)
				.phaseIndex(ctx != null ? ctx.getPhaseIndex() : null)
				.phaseName(ctx != null ? ctx.getPhaseName() : null)

				// Classificação
				.serviceType(serviceType)
				.httpMethod(request.method().name())
				.requestUrl(request.url().toString())

				// Classificação específica (CQRS/Maestro)
				.toElement(ctx != null ? ctx.getToElement() : null)
				.boundedContext(ctx != null ? ctx.getBoundedContext() : null)
				.aggregateName(ctx != null ? ctx.getAggregateName() : null)
				.commandName(ctx != null ? ctx.getCommandName() : null)

				// Timing
				.requestTime(requestTime)
				.responseTime(responseTime)
				.durationMs(durationMs)

				// Tamanho (não implementado nesta versão)
				.requestSizeBytes(null)
				.responseSizeBytes(null)

				// Resultado
				.httpStatusCode(response.statusCode().value())
				.resultType(classifyStatus(response.statusCode().value()))
				.errorMessage(errorMessage)

				// Metadados
				.tenantId(ctx != null ? ctx.getTenantId() : null)
				.createdAt(Instant.now())
				.build();
	}

	/**
	 * Cria métrica de requisição com erro (exception).
	 */
	private HttpRequestMetric createErrorMetric(
			ClientRequest request,
			Throwable throwable,
			ExecutionContext.Context ctx,
			String serviceType,
			Instant requestTime,
			Instant responseTime,
			long durationMs) {

		// Tentar extrair status code da exception (se for WebClientResponseException)
		int statusCode = 0;
		String errorMessage = throwable.getMessage();

		if (throwable instanceof org.springframework.web.reactive.function.client.WebClientResponseException) {
			org.springframework.web.reactive.function.client.WebClientResponseException wcre =
					(org.springframework.web.reactive.function.client.WebClientResponseException) throwable;
			statusCode = wcre.getStatusCode().value();
			errorMessage = String.format("HTTP %d - %s", statusCode, wcre.getResponseBodyAsString());
		}

		return HttpRequestMetric.builder()
				// Rastreamento
				.executionId(ctx != null ? ctx.getExecutionId() : null)
				.stepId(ctx != null ? ctx.getStepId() : null)
				.phaseIndex(ctx != null ? ctx.getPhaseIndex() : null)
				.phaseName(ctx != null ? ctx.getPhaseName() : null)

				// Classificação
				.serviceType(serviceType)
				.httpMethod(request.method().name())
				.requestUrl(request.url().toString())

				// Classificação específica
				.toElement(ctx != null ? ctx.getToElement() : null)
				.boundedContext(ctx != null ? ctx.getBoundedContext() : null)
				.aggregateName(ctx != null ? ctx.getAggregateName() : null)
				.commandName(ctx != null ? ctx.getCommandName() : null)

				// Timing
				.requestTime(requestTime)
				.responseTime(responseTime)
				.durationMs(durationMs)

				// Tamanho (não disponível em erro)
				.requestSizeBytes(null)
				.responseSizeBytes(null)

				// Resultado
				.httpStatusCode(statusCode != 0 ? statusCode : 999)  // 999 = erro de rede/timeout
				.resultType(statusCode != 0 ? classifyStatus(statusCode) : "NETWORK_ERROR")
				.errorMessage(errorMessage)

				// Metadados
				.tenantId(ctx != null ? ctx.getTenantId() : null)
				.createdAt(Instant.now())
				.build();
	}

	/**
	 * Detecta tipo de serviço pela URL.
	 */
	private String detectServiceType(String url) {
		if (url.contains(":8035") || url.contains("maestro")) {
			return "MAESTRO";
		}
		if (url.contains(":8052") || url.contains("persistence-crs")) {
			return "PERSISTENCE_CRS";
		}
		if (url.contains(":8055") || url.contains("persistence-q")) {
			return "PERSISTENCE_Q";
		}
		if (url.contains(":8010") || url.contains("auth")) {
			return "AUTH";
		}
		if (url.contains(":8083") || url.contains("ecom-suporte") || url.contains("ecom.suporte")) {
			return "ECOM_SUPORTE";
		}
		return "UNKNOWN";
	}

	/**
	 * Classifica status HTTP.
	 */
	private String classifyStatus(int statusCode) {
		if (statusCode >= 200 && statusCode < 300) {
			return "SUCCESS";
		}
		if (statusCode >= 300 && statusCode < 400) {
			return "REDIRECT";
		}
		if (statusCode >= 400 && statusCode < 500) {
			return "CLIENT_ERROR";
		}
		if (statusCode >= 500) {
			return "SERVER_ERROR";
		}
		return "UNKNOWN";
	}

	/**
	 * Constrói descrição contextual da requisição.
	 *
	 * Exemplos:
	 * - AUTH: "auth token"
	 * - PERSISTENCE-Q: "query: cliente" ou "consistency check: atendimento"
	 * - PERSISTENCE-CRS: "command: solicitar (atendimento)"
	 */
	private String buildDescription(ExecutionContext.Context ctx, String serviceType, String url) {
		if (ctx == null) {
			// Sem contexto - apenas identificar serviço
			if ("AUTH".equals(serviceType)) {
				return "auth token";
			}
			return null;
		}

		switch (serviceType) {
			case "AUTH":
				return "auth token";

			case "PERSISTENCE_Q":
				// Detectar se é query de entidade ou consistency check
				if (ctx.getCommandName() != null) {
					// Provavelmente é consistency check (validação eventual)
					return String.format("consistency check: %s", ctx.getAggregateName());
				} else if (ctx.getToElement() != null) {
					// Query de entidade para payload generation
					return String.format("query: %s", ctx.getToElement());
				}
				return "query";

			case "PERSISTENCE_CRS":
				// Comando CQRS
				if (ctx.getCommandName() != null && ctx.getAggregateName() != null) {
					return String.format("command: %s (%s)", ctx.getCommandName(), ctx.getAggregateName());
				} else if (ctx.getCommandName() != null) {
					return String.format("command: %s", ctx.getCommandName());
				}
				return "CQRS command";

			case "MAESTRO":
				if (ctx.getCommandName() != null) {
					return String.format("workflow: %s", ctx.getCommandName());
				}
				return "BPMN workflow";

			default:
				return null;
		}
	}
}
