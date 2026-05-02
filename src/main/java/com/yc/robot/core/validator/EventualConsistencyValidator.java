package com.yc.robot.core.validator;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.yc.robot.adapter.outbound.command.CommandClient;
import com.yc.robot.adapter.outbound.command.CommandClientFactory;
import com.yc.robot.adapter.outbound.projection.ProjectionClient;
import com.yc.robot.adapter.outbound.projection.ProjectionClientFactory;
import com.yc.robot.core.domain.client.AggregateState;
import com.yc.robot.core.domain.client.ProjectionState;
import com.yc.robot.config.ConsistencyProperties;
import com.yc.robot.core.domain.metrics.ConsistencyDelayMetric;
import com.yc.robot.core.exception.ConsistencyTimeoutException;
import com.yc.robot.core.repository.ConsistencyDelayMetricRepository;
import com.yc.robot.core.service.AdaptiveDelayCalculator;
import com.yc.robot.core.service.ExecutionContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Valida consistência eventual entre write model (persistence-crs) e read model (persistence-q).
 *
 * Aguarda até que ambos os modelos estejam sincronizados antes de prosseguir com
 * execução de comandos de transição. Usa retry com backoff exponencial.
 *
 * Fluxo:
 * 1. Buscar estado em persistence-crs (write model = fonte de verdade)
 * 2. Buscar estado em persistence-q (read model = projeção)
 * 3. Comparar campos configurados (status, aggregateid, etc.)
 * 4. Se consistente → retornar estado do write model
 * 5. Se inconsistente → aguardar e tentar novamente (backoff exponencial)
 * 6. Se timeout → lançar ConsistencyTimeoutException
 *
 * IMPORTANTE: 100% genérico - funciona com qualquer agregado/bounded context.
 *
 * CICLO 13: Delay Adaptativo baseado em histórico de métricas.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventualConsistencyValidator {

	private final CommandClientFactory commandClientFactory;
	private final ProjectionClientFactory projectionClientFactory;
	private final ConsistencyProperties properties;
	private final AdaptiveDelayCalculator adaptiveDelayCalculator;
	private final ConsistencyDelayMetricRepository metricRepository;

	/**
	 * Aguarda até que write model e read model estejam consistentes.
	 *
	 * @param aggregateId UUID do agregado
	 * @param boundedContext Bounded context (ex: "assistencia")
	 * @param aggregateName Nome do agregado (ex: "atendimento")
	 * @param tenantId Tenant ID
	 * @param expectedAggregateState Status esperado do agregado (opcional - null = não validar)
	 * @return Estado do agregado (do persistence-crs / write model)
	 * @throws ConsistencyTimeoutException se timeout excedido ou max retries atingido
	 */
	public Map<String, Object> waitForConsistency(
			String aggregateId,
			String boundedContext,
			String aggregateName,
			String tenantId,
			String expectedAggregateState) {

		// Se validação desabilitada, retorna estado do write model imediatamente
		if (!properties.isEnabled()) {
			log.debug("Validação de consistência eventual DESABILITADA - pulando verificação");
			AggregateState state = fetchWriteModelState(aggregateId, boundedContext, aggregateName, tenantId);
			return state.getRawData();
		}

		log.info("Iniciando validação de consistência eventual: aggregateId={}, entity={}, expectedAggregateState={}",
				aggregateId, aggregateName, expectedAggregateState);

		// CICLO 13: Calcular delay inicial adaptativo baseado em histórico
		Instant commandExecutedAt = Instant.now();
		long initialDelay = adaptiveDelayCalculator.calculateSuggestedDelay(boundedContext, aggregateName);

		long startTime = System.currentTimeMillis();
		int retryCount = 0;
		long currentDelay = initialDelay;

		while (retryCount <= properties.getMaxRetries()) {
			try {
				// 1. Buscar estado do write model (CommandClient)
				AggregateState writeModelState = fetchWriteModelState(
						aggregateId, boundedContext, aggregateName, tenantId);

				// 2. Buscar estado do read model (ProjectionClient)
				ProjectionState readModelState = fetchReadModelState(
						aggregateId, aggregateName, tenantId);

				// 3. Comparar estados
				if (isConsistent(writeModelState, readModelState, expectedAggregateState)) {
					long elapsedMs = System.currentTimeMillis() - startTime;
					log.info("✅ Consistência eventual confirmada após {} tentativas ({}ms)",
							retryCount, elapsedMs);
					log.info("✅ Estado do WRITE MODEL - aggregateId: {}, status: {}",
							writeModelState.getAggregateId(), writeModelState.getStatus());
					log.info("✅ Estado do WRITE MODEL - campos disponíveis: {}", writeModelState.getRawData().keySet());
					log.info("✅ Estado COMPLETO do WRITE MODEL: {}", writeModelState.getRawData());

					// CICLO 13: Registrar métrica de consistency delay
					saveConsistencyDelayMetric(
							aggregateId, boundedContext, aggregateName, tenantId,
							commandExecutedAt, initialDelay, retryCount);

					return writeModelState.getRawData(); // ✅ SUCESSO (retornar rawData para manter compatibilidade)
				}

				// 4. Verificar timeout
				long elapsedMs = System.currentTimeMillis() - startTime;
				if (elapsedMs >= properties.getTimeoutMs()) {
					throw new ConsistencyTimeoutException(
							String.format(
									"Timeout aguardando consistência eventual após %d tentativas (%dms). " +
											"Write model: %s, Read model: %s",
									retryCount, elapsedMs, writeModelState.getRawData(),
									readModelState != null ? readModelState.getRawData() : null));
				}

				// 5. Log e aguardar antes do próximo retry
				log.debug("Inconsistência detectada (retry {}/{}). Aguardando {}ms...",
						retryCount + 1, properties.getMaxRetries(), currentDelay);

				Thread.sleep(currentDelay);

				// 6. Aumentar delay (backoff exponencial)
				retryCount++;
				currentDelay = Math.min(
						(long) (currentDelay * properties.getBackoffMultiplier()),
						properties.getMaxDelayMs());

			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new ConsistencyTimeoutException(
						"Thread interrompida aguardando consistência eventual", e);
			}
		}

		// Máximo de retries excedido
		throw new ConsistencyTimeoutException(
				String.format("Máximo de tentativas excedido: %d retries", properties.getMaxRetries()));
	}

	/**
	 * Busca estado do agregado no write model (CommandClient).
	 *
	 * @return Estado normalizado do agregado
	 * @throws IllegalStateException se erro na busca
	 */
	private AggregateState fetchWriteModelState(
			String aggregateId,
			String boundedContext,
			String aggregateName,
			String tenantId) {

		try {
			CommandClient commandClient = commandClientFactory.getClient(boundedContext, aggregateName);
			AggregateState state = commandClient.getAggregateById(
					boundedContext, aggregateName, aggregateId, tenantId);

			log.debug("Write model state: aggregateId={}, status={}", state.getAggregateId(), state.getStatus());
			return state;

		} catch (Exception e) {
			log.error("Erro ao buscar estado do write model: {}", e.getMessage(), e);
			throw new IllegalStateException(
					"Falha ao buscar estado do write model: " + e.getMessage(), e);
		}
	}

	/**
	 * Busca estado do agregado no read model (ProjectionClient).
	 *
	 * @return Estado normalizado da projeção (ou null se ainda não propagado)
	 */
	private ProjectionState fetchReadModelState(
			String aggregateId,
			String aggregateName,
			String tenantId) {

		try {
			ProjectionClient projectionClient = projectionClientFactory.getClient(aggregateName);
			ProjectionState state = projectionClient.queryByAggregateId(
					aggregateName, aggregateId, tenantId);

			log.debug("Read model state: aggregateId={}, status={}",
					state != null ? state.getAggregateId() : null,
					state != null ? state.getStatus() : null);
			return state;

		} catch (Exception e) {
			// Read model pode ainda não ter o agregado (eventual consistency)
			log.debug("Agregado ainda não disponível no read model: {}", e.getMessage());
			return null;
		}
	}

	/**
	 * Verifica se write model e read model estão consistentes.
	 *
	 * Compara campos configurados em properties.compareFields.
	 *
	 * IMPORTANTE: Trata diferença de nomenclatura entre modelos:
	 * - Write model usa "id" para identificador do agregado
	 * - Read model usa "aggregateid" para identificador do agregado
	 * Ao comparar "aggregateid", busca "id" no write model se "aggregateid" não existir.
	 *
	 * CICLO 14: Se expectedAggregateState fornecido, valida que agregado atingiu aquele estado.
	 *
	 * @param writeModelState Estado do write model
	 * @param readModelState Estado do read model
	 * @param expectedAggregateState Status esperado do agregado (opcional)
	 * @return true se consistente, false caso contrário
	 */
	private boolean isConsistent(
			AggregateState writeModelState,
			ProjectionState readModelState,
			String expectedAggregateState) {

		log.info("⚪ COMPARANDO WRITE MODEL vs READ MODEL");
		log.info("⚪ WRITE MODEL - rawData.keys: {}", writeModelState.getRawData().keySet());
		log.info("⚪ WRITE MODEL - status: {}", writeModelState.getStatus());
		log.info("⚪ WRITE MODEL - aggregateId: {}", writeModelState.getAggregateId());

		// Caso 1: Read model ainda não tem o agregado
		if (readModelState == null) {
			log.info("⚪ READ MODEL - ainda não possui o agregado (null)");
			return false;
		}

		log.info("⚪ READ MODEL - rawData.keys: {}", readModelState.getRawData().keySet());
		log.info("⚪ READ MODEL - status: {}", readModelState.getStatus());
		log.info("⚪ READ MODEL - aggregateId: {}", readModelState.getAggregateId());

		// Caso 2: Validar que agregado atingiu expectedAggregateState (se fornecido)
		if (expectedAggregateState != null && !expectedAggregateState.isBlank()) {
			String currentStatus = writeModelState.getStatus();
			String currentStatusStr = normalizeValue(currentStatus);
			String expectedStatusStr = normalizeValue(expectedAggregateState);

			log.info("⚪ VALIDAÇÃO expectedAggregateState: atual='{}', esperado='{}'", currentStatusStr, expectedStatusStr);

			if (!Objects.equals(currentStatusStr, expectedStatusStr)) {
				log.info("❌ Agregado ainda NÃO atingiu estado esperado: atual='{}', esperado='{}'",
						currentStatusStr, expectedStatusStr);
				return false;
			}

			log.info("✅ Agregado atingiu estado esperado: '{}'", expectedStatusStr);
		}

		// Caso 3: Comparar campos configurados (usando rawData para acessar campos adicionais)
		log.info("⚪ Comparando campos configurados: {}", properties.getCompareFields());
		for (String field : properties.getCompareFields()) {
			Object writeValue = getFieldValue(writeModelState.getRawData(), field);
			Object readValue = getFieldValue(readModelState.getRawData(), field);

			// Normalizar comparação (case-insensitive para strings)
			String writeStr = normalizeValue(writeValue);
			String readStr = normalizeValue(readValue);

			log.info("⚪ Campo '{}': write='{}', read='{}'", field, writeStr, readStr);

			if (!Objects.equals(writeStr, readStr)) {
				log.info("❌ Campo '{}' INCONSISTENTE: write='{}', read='{}'",
						field, writeStr, readStr);
				return false;
			}
		}

		// ✅ CONSISTENTE
		log.info("✅ Estados CONSISTENTES: {}", properties.getCompareFields());
		return true;
	}

	/**
	 * Obtém valor de campo tratando diferença de nomenclatura entre write/read models.
	 *
	 * Se campo for "aggregateid" e não existir no map, tenta buscar "id" (write model).
	 * Se campo for "id" e não existir no map, tenta buscar "aggregateid" (read model).
	 *
	 * @param state Map com dados do modelo
	 * @param field Nome do campo a buscar
	 * @return Valor do campo (ou null se não encontrado)
	 */
	private Object getFieldValue(Map<String, Object> state, String field) {
		// Caso 1: Buscar campo de forma case-insensitive
		for (Map.Entry<String, Object> entry : state.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(field)) {
				return entry.getValue();
			}
		}

		// Caso 2: Campo "aggregateid" não existe → tentar "id" (write model) - case-insensitive
		if ("aggregateid".equalsIgnoreCase(field)) {
			for (Map.Entry<String, Object> entry : state.entrySet()) {
				if (entry.getKey().equalsIgnoreCase("id")) {
					log.debug("Campo 'aggregateid' não encontrado, usando 'id' do write model");
					return entry.getValue();
				}
			}
		}

		// Caso 3: Campo "id" não existe → tentar "aggregateid" (read model) - case-insensitive
		if ("id".equalsIgnoreCase(field)) {
			for (Map.Entry<String, Object> entry : state.entrySet()) {
				if (entry.getKey().equalsIgnoreCase("aggregateid")) {
					log.debug("Campo 'id' não encontrado, usando 'aggregateid' do read model");
					return entry.getValue();
				}
			}
		}

		// Caso 4: Campo não encontrado
		return null;
	}

	/**
	 * Normaliza valor para comparação (case-insensitive, trim).
	 *
	 * @param value Valor a normalizar
	 * @return Valor normalizado (ou null)
	 */
	private String normalizeValue(Object value) {
		if (value == null) {
			return null;
		}
		return value.toString().toLowerCase().trim();
	}

	/**
	 * Sobrecarga para String direto.
	 */
	private String normalizeValue(String value) {
		if (value == null) {
			return null;
		}
		return value.toLowerCase().trim();
	}

	/**
	 * Registra métrica de delay de consistência eventual.
	 *
	 * Salva no banco H2 para análise posterior e cálculo de delay adaptativo.
	 *
	 * CICLO 13: Adaptive Consistency Delay
	 *
	 * @param aggregateId UUID do agregado
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param tenantId Tenant ID
	 * @param commandExecutedAt Timestamp de execução do comando (antes de waitForConsistency)
	 * @param initialDelayMs Delay inicial usado
	 * @param retriesUsed Número de retries necessários
	 */
	private void saveConsistencyDelayMetric(
			String aggregateId,
			String boundedContext,
			String aggregateName,
			String tenantId,
			Instant commandExecutedAt,
			long initialDelayMs,
			int retriesUsed) {

		try {
			// Calcular propagation delay real
			Instant consistencyAchievedAt = Instant.now();
			long propagationDelayMs = consistencyAchievedAt.toEpochMilli() - commandExecutedAt.toEpochMilli();

			// Capturar contexto de execução (se disponível)
			ExecutionContext.Context ctx = ExecutionContext.get();
			String executionId = ctx != null ? ctx.getExecutionId() : null;
			Integer stepId = ctx != null ? ctx.getStepId() : null;
			Integer phaseIndex = ctx != null ? ctx.getPhaseIndex() : null;
			String phaseName = ctx != null ? ctx.getPhaseName() : null;

			// Construir métrica
			ConsistencyDelayMetric metric = ConsistencyDelayMetric.builder()
					.aggregateId(aggregateId)
					.boundedContext(boundedContext)
					.aggregateName(aggregateName)
					.executionId(executionId)
					.stepId(stepId)
					.phaseIndex(phaseIndex)
					.phaseName(phaseName)
					.commandExecutedAt(commandExecutedAt)
					.consistencyAchievedAt(consistencyAchievedAt)
					.propagationDelayMs(propagationDelayMs)
					.retriesUsed(retriesUsed)
					.initialDelayMs(initialDelayMs)
					.tenantId(tenantId)
					.createdAt(Instant.now())
					.build();

			// Salvar no banco H2
			metricRepository.save(metric);

			log.debug("Métrica de consistency delay registrada: aggregateId={}, propagationDelayMs={}, retriesUsed={}",
					aggregateId, propagationDelayMs, retriesUsed);

		} catch (Exception e) {
			// Não falhar validação se falhar ao salvar métrica
			log.warn("Erro ao salvar métrica de consistency delay: {}", e.getMessage());
		}
	}
}
