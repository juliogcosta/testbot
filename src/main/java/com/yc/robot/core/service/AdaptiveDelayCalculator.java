package com.yc.robot.core.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;

import com.yc.robot.config.ConsistencyProperties;
import com.yc.robot.core.domain.metrics.ConsistencyDelayMetric;
import com.yc.robot.core.repository.ConsistencyDelayMetricRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Calculador de delay adaptativo para validação de consistência eventual.
 *
 * Algoritmo EWMA (Exponentially Weighted Moving Average):
 * 1. Consultar histórico de ConsistencyDelayMetric (lookback window: 3 minutos)
 * 2. Limitar às últimas 8 requisições (ou menos se amostra menor)
 * 3. Calcular EWMA de propagationDelayMs (média ponderada exponencial)
 * 4. Aplicar margem de segurança (safetyMargin)
 * 5. Clamp entre min/max configurados
 * 6. Fallback para delay estático se sem dados históricos
 *
 * Benefícios:
 * - Reduz requisições desnecessárias ao persistence-q quando propagação é rápida
 * - Adapta-se automaticamente em alta carga (quando propagação demora mais)
 * - Dá mais peso a observações recentes (EWMA)
 * - Melhora eficiência do exp-robot em diferentes cenários de carga
 *
 * Exemplo:
 * - EWMA calculado das últimas 8 requisições (3 min): 80ms
 * - safetyMargin = 1.2 (20%)
 * - Delay sugerido = 80 * 1.2 = 96ms
 * - Se min=50ms, max=5000ms → retorna 96ms (dentro do range)
 *
 * CICLO 13: Adaptive Consistency Delay (EWMA com limite de 8 amostras)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdaptiveDelayCalculator {

	private final ConsistencyDelayMetricRepository metricRepository;
	private final ConsistencyProperties properties;

	/**
	 * Calcula delay inicial sugerido baseado em histórico de métricas.
	 *
	 * Usa EWMA (Exponentially Weighted Moving Average) para dar mais peso a observações recentes.
	 * Limita a amostra às últimas 8 requisições dentro da janela temporal (3 minutos).
	 *
	 * @param boundedContext Bounded context do agregado
	 * @param aggregateName Nome do agregado
	 * @return Delay sugerido em milissegundos
	 */
	public long calculateSuggestedDelay(String boundedContext, String aggregateName) {
		// Se delay adaptativo desabilitado, usar delay estático
		if (!properties.isAdaptiveDelayEnabled()) {
			log.debug("Delay adaptativo DESABILITADO - usando delay estático: {}ms",
					properties.getInitialDelayMs());
			return properties.getInitialDelayMs();
		}

		try {
			// 1. Calcular timestamp do lookback window (3 minutos)
			int lookbackMinutes = properties.getAdaptiveDelayLookbackMinutes();
			Instant since = Instant.now().minusSeconds(lookbackMinutes * 60L);

			log.debug("Consultando histórico de consistência (EWMA): boundedContext={}, aggregateName={}, lookback={}min",
					boundedContext, aggregateName, lookbackMinutes);

			// 2. Buscar métricas ordenadas por timestamp (mais recentes primeiro)
			List<ConsistencyDelayMetric> recentMetrics = metricRepository.findRecentByBoundedContext(
					boundedContext, since);

			// Filtrar por aggregateName e limitar às últimas 8 requisições
			recentMetrics = recentMetrics.stream()
					.filter(m -> aggregateName.equals(m.getAggregateName()))
					.limit(8)  // Limita a no máximo 8 amostras mais recentes
					.toList();

			// 3. Se sem dados históricos, usar delay estático (fallback)
			if (recentMetrics.isEmpty()) {
				log.debug("Sem dados históricos para {} / {} - usando delay estático: {}ms",
						boundedContext, aggregateName, properties.getInitialDelayMs());
				return properties.getInitialDelayMs();
			}

			// 4. Calcular EWMA (Exponentially Weighted Moving Average)
			double alpha = properties.getEwmaAlpha(); // Peso para observações recentes (default: 0.3)
			double ewma = calculateEWMA(recentMetrics, alpha);

			log.debug("Cálculo EWMA: samples={}, alpha={}, ewma={}ms",
					recentMetrics.size(), alpha, ewma);

			// 5. Aplicar margem de segurança
			double safetyMargin = properties.getAdaptiveDelaySafetyMargin();
			long suggestedDelay = Math.round(ewma * safetyMargin);

			log.debug("Cálculo adaptativo: ewma={}, safetyMargin={}, suggestedDelay={}ms",
					ewma, safetyMargin, suggestedDelay);

			// 6. Clamp entre min/max configurados
			long minDelay = properties.getMinAdaptiveDelayMs();
			long maxDelay = properties.getMaxAdaptiveDelayMs();
			long clampedDelay = Math.max(minDelay, Math.min(maxDelay, suggestedDelay));

			if (clampedDelay != suggestedDelay) {
				log.debug("Delay ajustado por limites: suggestedDelay={} → clampedDelay={} (min={}, max={})",
						suggestedDelay, clampedDelay, minDelay, maxDelay);
			}

			log.info("Delay adaptativo (EWMA) calculado para {} / {}: {}ms (baseado em {} amostras [max 8], ewma={}ms)",
					boundedContext, aggregateName, clampedDelay, recentMetrics.size(), Math.round(ewma));

			return clampedDelay;

		} catch (Exception e) {
			log.error("Erro ao calcular delay adaptativo - usando delay estático: {}", e.getMessage(), e);
			return properties.getInitialDelayMs();
		}
	}

	/**
	 * Calcula EWMA (Exponentially Weighted Moving Average) dos propagation delays.
	 *
	 * Fórmula iterativa:
	 * - EWMA[0] = valor mais recente
	 * - EWMA[i] = alpha * valor[i] + (1 - alpha) * EWMA[i-1]
	 *
	 * Onde:
	 * - alpha = peso para observação atual (0 < alpha < 1)
	 * - alpha alto (0.5-0.7) = mais responsivo a mudanças recentes
	 * - alpha baixo (0.1-0.3) = mais estável, menos sensível a outliers
	 *
	 * @param metrics Métricas ordenadas por timestamp (mais recentes primeiro)
	 * @param alpha Peso para observações recentes (0.0 - 1.0)
	 * @return EWMA calculado
	 */
	private double calculateEWMA(List<ConsistencyDelayMetric> metrics, double alpha) {
		if (metrics.isEmpty()) {
			return 0.0;
		}

		// Inicializar EWMA com o valor mais recente
		double ewma = metrics.get(0).getPropagationDelayMs().doubleValue();

		// Iterar sobre métricas (da mais recente para a mais antiga)
		for (int i = 1; i < metrics.size(); i++) {
			long currentValue = metrics.get(i).getPropagationDelayMs();
			ewma = alpha * currentValue + (1.0 - alpha) * ewma;
		}

		return ewma;
	}

	/**
	 * Calcula estatísticas detalhadas de propagation delay.
	 *
	 * Útil para dashboards e análise de performance.
	 *
	 * @param boundedContext Bounded context do agregado
	 * @param aggregateName Nome do agregado
	 * @return Estatísticas de delay (avg, p50, p95, firstAttemptSuccessRate)
	 */
	public DelayStatistics getDelayStatistics(String boundedContext, String aggregateName) {
		int lookbackMinutes = properties.getAdaptiveDelayLookbackMinutes();
		Instant since = Instant.now().minusSeconds(lookbackMinutes * 60L);

		try {
			Double avgDelay = metricRepository.findAverageDelayByBoundedContextAndAggregate(
					boundedContext, aggregateName, since);
			Double p50Delay = metricRepository.findP50DelayByBoundedContextAndAggregate(
					boundedContext, aggregateName, since);
			Double p95Delay = metricRepository.findP95DelayByBoundedContextAndAggregate(
					boundedContext, aggregateName, since);
			Double firstAttemptSuccessRate = metricRepository.findFirstAttemptSuccessRate(
					boundedContext, aggregateName, since);

			return DelayStatistics.builder()
					.boundedContext(boundedContext)
					.aggregateName(aggregateName)
					.lookbackMinutes(lookbackMinutes)
					.avgDelayMs(avgDelay != null ? avgDelay.longValue() : null)
					.p50DelayMs(p50Delay != null ? p50Delay.longValue() : null)
					.p95DelayMs(p95Delay != null ? p95Delay.longValue() : null)
					.firstAttemptSuccessRate(firstAttemptSuccessRate != null ? firstAttemptSuccessRate : 0.0)
					.suggestedDelayMs(calculateSuggestedDelay(boundedContext, aggregateName))
					.build();

		} catch (Exception e) {
			log.error("Erro ao calcular estatísticas de delay: {}", e.getMessage(), e);
			return DelayStatistics.builder()
					.boundedContext(boundedContext)
					.aggregateName(aggregateName)
					.lookbackMinutes(lookbackMinutes)
					.suggestedDelayMs(properties.getInitialDelayMs())
					.build();
		}
	}

	/**
	 * DTO para estatísticas de delay.
	 */
	@lombok.Data
	@lombok.Builder
	public static class DelayStatistics {
		private String boundedContext;
		private String aggregateName;
		private int lookbackMinutes;
		private Long avgDelayMs;
		private Long p50DelayMs;
		private Long p95DelayMs;
		private Double firstAttemptSuccessRate; // 0.0 - 100.0
		private Long suggestedDelayMs;
	}
}
