package com.yc.robot.config;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import com.yc.robot.core.service.HttpRequestTrackerFilter;

import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.netty.http.client.HttpClient;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class RestClientConfig {

	private final ApplicationProperties properties;
	private final HttpRequestTrackerFilter httpRequestTrackerFilter;

	@Bean(name = "persistenceCrsWebClient")
	public WebClient persistenceCrsWebClient() {
		return createWebClient(
				properties.getPersistenceCrs().getBaseUrl(),
				properties.getPersistenceCrs().getTimeout());
	}

	@Bean(name = "persistenceQWebClient")
	public WebClient persistenceQWebClient() {
		return createWebClient(
				properties.getPersistenceQ().getBaseUrl(),
				properties.getPersistenceQ().getTimeout());
	}

	@Bean(name = "maestroWebClient")
	public WebClient maestroWebClient() {
		return createWebClient(
				properties.getMaestro().getBaseUrl(),
				properties.getMaestro().getTimeout());
	}

	@Bean(name = "authWebClient")
	public WebClient authWebClient() {
		return createWebClient(
				properties.getAuth().getBaseUrl(),
				properties.getAuth().getTimeout());
	}

	@Bean(name = "ecomAtendimentoWebClient")
	public WebClient ecomAtendimentoWebClient() {
		return createWebClient(
				properties.getEcomAtendimento().getBaseUrl(),
				properties.getEcomAtendimento().getTimeout());
	}

	@Bean(name = "ecomAtendimentoProjectionWebClient")
	public WebClient ecomAtendimentoProjectionWebClient() {
		return createWebClient(
				properties.getEcomAtendimentoProjection().getBaseUrl(),
				properties.getEcomAtendimentoProjection().getTimeout());
	}

	@Bean(name = "ecomSuporteWebClient")
	public WebClient ecomSuporteWebClient() {
		return createWebClient(
				properties.getEcomSuporte().getBaseUrl(),
				properties.getEcomSuporte().getTimeout());
	}

	/**
	 * Bean RestTemplate para uso em chamadas síncronas (blocking).
	 * Usado principalmente para proxy de métricas do Maestro.
	 *
	 * @return RestTemplate configurado
	 */
	@Bean
	public RestTemplate restTemplate() {
		log.info("Creating RestTemplate bean for Maestro metrics proxy");
		return new RestTemplate();
	}

	private WebClient createWebClient(String baseUrl, int timeoutMs) {
		HttpClient httpClient = HttpClient.create()
				.option(ChannelOption.CONNECT_TIMEOUT_MILLIS, timeoutMs)
				.responseTimeout(Duration.ofMillis(timeoutMs))
				.doOnConnected(conn -> conn
						.addHandlerLast(new ReadTimeoutHandler(timeoutMs, TimeUnit.MILLISECONDS))
						.addHandlerLast(new WriteTimeoutHandler(timeoutMs, TimeUnit.MILLISECONDS)));

		log.info("WebClient configured for baseUrl: {}, timeout: {}ms (with HTTP metrics tracking)", baseUrl, timeoutMs);

		return WebClient.builder()
				.baseUrl(baseUrl)
				.clientConnector(new ReactorClientHttpConnector(httpClient))
				.filter(httpRequestTrackerFilter)  // CICLO 10: Rastreamento automático de métricas HTTP
				.build();
	}
}
