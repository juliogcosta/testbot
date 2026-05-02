package com.yc.robot.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import lombok.Data;

/**
 * Configurações para validação de consistência eventual entre write model e read model.
 *
 * Usado por EventualConsistencyValidator para configurar:
 * - Número de retries
 * - Delays e backoff exponencial
 * - Timeout total
 * - Campos a comparar
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "robot.consistency")
public class ConsistencyProperties {

	/**
	 * Habilitar validação de consistência eventual.
	 * Default: true (habilitado em todos os ambientes)
	 */
	private boolean enabled = true;

	/**
	 * Número máximo de tentativas antes de timeout.
	 * Default: 10
	 */
	private int maxRetries = 10;

	/**
	 * Delay inicial entre tentativas (ms).
	 * Default: 100ms
	 */
	private long initialDelayMs = 100;

	/**
	 * Delay máximo entre tentativas (ms).
	 * Default: 5000ms (5s)
	 */
	private long maxDelayMs = 5000;

	/**
	 * Multiplicador para backoff exponencial.
	 * Default: 2.0 (delay dobra a cada retry)
	 */
	private double backoffMultiplier = 2.0;

	/**
	 * Timeout total em milissegundos.
	 * Default: 20000ms (20s)
	 */
	private long timeoutMs = 20000;

	/**
	 * Campos a comparar entre write model e read model.
	 * Default: ["status", "aggregateid"]
	 */
	private List<String> compareFields = Arrays.asList("status", "aggregateid");

	// ==================== Delay Adaptativo (CICLO 13) ====================

	/**
	 * Habilitar delay adaptativo baseado em histórico de métricas.
	 *
	 * Quando habilitado:
	 * - Consulta histórico de ConsistencyDelayMetric (lookback window)
	 * - Calcula média de propagation delay
	 * - Ajusta initialDelayMs dinamicamente
	 *
	 * Benefícios:
	 * - Reduz requisições desnecessárias em sistema rápido
	 * - Adapta-se automaticamente em alta carga
	 *
	 * Default: true
	 */
	private boolean adaptiveDelayEnabled = true;

	/**
	 * Janela de tempo para calcular média de propagation delay (em minutos).
	 *
	 * Exemplo: 3 minutos = consulta métricas dos últimos 3 minutos.
	 *
	 * Valores recomendados:
	 * - 3-5 min: Responde rápido a mudanças de carga
	 * - 10-15 min: Mais estável, menos sensível a outliers
	 *
	 * Default: 3 minutos
	 */
	private int adaptiveDelayLookbackMinutes = 3;

	/**
	 * Margem de segurança aplicada ao delay calculado (multiplicador).
	 *
	 * Exemplo: safetyMargin=1.2 → delay sugerido = média * 1.2 (20% maior)
	 *
	 * Justificativa:
	 * - Evitar retries desnecessários se propagação variar ligeiramente
	 * - Margem de erro para outliers
	 *
	 * Valores recomendados:
	 * - 1.1 - 1.3 (10-30% de margem)
	 *
	 * Default: 1.2 (20%)
	 */
	private double adaptiveDelaySafetyMargin = 1.2;

	/**
	 * Delay mínimo permitido pelo algoritmo adaptativo (ms).
	 *
	 * Mesmo que histórico mostre propagação muito rápida (ex: 10ms),
	 * o delay nunca será menor que este valor.
	 *
	 * Justificativa:
	 * - Evitar sobrecarga no persistence-q com requisições muito frequentes
	 * - Dar tempo mínimo para propagação
	 *
	 * Default: 50ms
	 */
	private long minAdaptiveDelayMs = 50;

	/**
	 * Delay máximo permitido pelo algoritmo adaptativo (ms).
	 *
	 * Mesmo que histórico mostre propagação lenta (ex: 10s),
	 * o delay nunca será maior que este valor.
	 *
	 * Justificativa:
	 * - Evitar espera excessiva (usar retries em vez de delay muito alto)
	 * - Limitar impacto de outliers extremos
	 *
	 * Default: 5000ms (5s)
	 */
	private long maxAdaptiveDelayMs = 5000;

	/**
	 * Peso (alpha) para EWMA (Exponentially Weighted Moving Average).
	 *
	 * Fórmula: EWMA[i] = alpha * valor[i] + (1 - alpha) * EWMA[i-1]
	 *
	 * Valores recomendados:
	 * - 0.1 - 0.3: Mais estável, menos sensível a outliers
	 * - 0.5 - 0.7: Mais responsivo a mudanças recentes de carga
	 *
	 * Default: 0.3 (30% de peso para observações recentes)
	 */
	private double ewmaAlpha = 0.3;
}
