package com.yc.robot.core.service.maestro;

import com.yc.robot.adapter.outbound.projection.ProjectionClientFactory;
import com.yc.robot.adapter.outbound.projection.ProjectionClient;
import com.yc.robot.config.PollingProperties;
import com.yc.robot.config.PollingProperties.CommandPollingConfig;
import com.yc.robot.core.domain.client.ProjectionState;
import com.yc.robot.core.service.SpecificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Poller para localizar aggregateId após comando de criação assíncrono via Maestro.
 *
 * Quando Maestro retorna processInstance = "PENDING_DATA_ID", o comando foi
 * despachado de forma assíncrona. O polling usa o campo "protocolo" para
 * localizar o agregado no read model (persistence-q).
 *
 * Estratégia de backoff exponencial com configuração por comando:
 * - Valores padrão: 500ms inicial, 2000ms máximo, 20 tentativas
 * - Pode ser customizado por comando via application.yml
 * - Exemplo: comando "finalizar" pode ter 1000ms inicial, 8 tentativas
 *
 * IMPORTANTE: Este service NÃO modifica EventualConsistencyValidator.
 * É um componente isolado para polling específico do Maestro.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AggregateCreationPoller {

    private final ProjectionClientFactory projectionClientFactory;
    private final SpecificationService specificationService;
    private final PollingProperties pollingProperties;

    /**
     * Faz polling no read model até localizar aggregateId usando protocolo.
     *
     * Usa ProjectionClientFactory para selecionar client apropriado:
     * - EcomAtendimentoProjectionClient (se enabled) → GET /api/projection/atendimento/protocolo/{protocolo}
     * - PersistenceQProjectionClient (genérico) → POST / com filtros {protocolo: ...}
     *
     * IMPORTANTE: Usa configuração de polling específica do comando (ou padrão se não configurado).
     *
     * @param protocolo Protocolo (UUID) usado no comando de criação
     * @param tenantId Tenant ID
     * @param commandName Nome do comando (ex: "solicitar", "finalizar") para buscar config específica
     * @param commandSentTimestamp Timestamp (epoch millis) de quando comando foi enviado ao Maestro
     * @return AggregateId (UUID) localizado
     * @throws PollingTimeoutException se timeout após maxAttempts tentativas
     * @throws IllegalStateException se especificações não carregadas
     */
    public String pollUntilFound(String protocolo, String tenantId, String commandName, long commandSentTimestamp) {
        log.info("Iniciando polling para localizar aggregateId: protocolo={}, tenantId={}, commandName={}",
                protocolo, tenantId, commandName);

        if (!specificationService.isLoaded()) {
            throw new IllegalStateException("Especificações não carregadas. Use POST /specs/load primeiro.");
        }

        String aggregateName = specificationService.getCurrentSpec().getAggregateType();

        // Selecionar ProjectionClient apropriado via factory
        ProjectionClient projectionClient = projectionClientFactory.getClient(aggregateName);
        log.info("ProjectionClient selecionado para polling: {} (baseUrl: {})",
                projectionClient.getClass().getSimpleName(), projectionClient.getBaseUrl());

        // Obter configuração de polling específica do comando (ou padrão)
        CommandPollingConfig config = pollingProperties.getConfigForCommand(commandName);
        log.info("🔍 [POLLING-CONFIG] Comando: '{}' | InitialDelay: {}ms | MaxDelay: {}ms | MaxAttempts: {} | BackoffMultiplier: {}",
                commandName, config.getInitialDelayMs(), config.getMaxDelayMs(), config.getMaxAttempts(), config.getBackoffMultiplier());

        int currentDelay = config.getInitialDelayMs();
        long startTime = System.currentTimeMillis();

        log.info("🔍 [POLLING-START] Protocolo: {} | Comando: {} | TenantId: {} | AggregateType: {} | StartTime: {}",
                protocolo, commandName, tenantId, aggregateName, startTime);

        for (int attempt = 1; attempt <= config.getMaxAttempts(); attempt++) {
            // ✅ AGUARDAR ANTES DE CADA QUERY
            try {
                if (attempt == 1) {
                    // Primeira tentativa: usa initialDelay
                    log.info("⏱️  [POLLING-WAIT] Aguardando {}ms antes da tentativa {} (initialDelay)", currentDelay, attempt);
                    Thread.sleep(currentDelay);
                } else {
                    // Tentativas seguintes: usa currentDelay calculado
                    log.info("⏱️  [POLLING-WAIT] Aguardando {}ms antes da tentativa {} (backoff: {}x)", currentDelay, attempt, config.getBackoffMultiplier());
                    Thread.sleep(currentDelay);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                long duration = System.currentTimeMillis() - startTime;
                log.error("Polling interrompido durante wait: protocolo={}, attempt={}, duration={}ms", protocolo, attempt, duration, e);
                throw new RuntimeException("Polling interrompido: " + e.getMessage(), e);
            }

            long attemptStartTime = System.currentTimeMillis();
            long timeSinceCommandSent = attemptStartTime - commandSentTimestamp;
            long timeSincePollingStart = attemptStartTime - startTime;

            log.info("🔍 [POLLING-ATTEMPT-{}] Protocolo: {} | Comando: {} | DelayUsado: {}ms | TimeSinceCommandSent: {}ms | TimeSincePollingStart: {}ms",
                    attempt, protocolo, commandName, currentDelay, timeSinceCommandSent, timeSincePollingStart);

            try {
                // Buscar no read model usando protocolo
                Map<String, Object> filters = Map.of("protocolo", protocolo);
                long queryStartTime = System.currentTimeMillis();

                List<ProjectionState> results = projectionClient.query(
                        aggregateName,
                        filters,
                        tenantId,
                        1  // limit=1 (esperamos apenas 1 resultado)
                );

                long queryDuration = System.currentTimeMillis() - queryStartTime;
                long queryEndTime = System.currentTimeMillis();
                long timeSinceCommandSentAtQuery = queryEndTime - commandSentTimestamp;

                log.info("🔍 [POLLING-QUERY] Attempt: {} | QueryDuration: {}ms | ResultsFound: {} | TimeSinceCommandSent: {}ms",
                        attempt, queryDuration, results != null ? results.size() : 0, timeSinceCommandSentAtQuery);

                // Verificar se encontrou agregado
                if (results != null && !results.isEmpty()) {
                    ProjectionState projection = results.get(0);
                    String aggregateId = projection.getAggregateId();

                    if (aggregateId != null && !aggregateId.isBlank()) {
                        long pollingDuration = System.currentTimeMillis() - startTime;
                        long totalDurationSinceCommand = System.currentTimeMillis() - commandSentTimestamp;

                        log.info("✅ [POLLING-SUCCESS] Protocolo: {} | AggregateId: {} | Comando: {} | TotalAttempts: {} | PollingDuration: {}ms | TotalTimeSinceCommandSent: {}ms | AvgDelayPerAttempt: {}ms",
                                protocolo, aggregateId, commandName, attempt, pollingDuration, totalDurationSinceCommand, pollingDuration / attempt);
                        return aggregateId;
                    } else {
                        log.warn("Agregado encontrado mas sem aggregateId válido: protocolo={}, rawData={}",
                                protocolo, projection.getRawData() != null ? projection.getRawData().keySet() : "null");
                    }
                }

                // Calcular próximo delay (será usado no início da próxima iteração)
                if (attempt < config.getMaxAttempts()) {
                    int nextDelay = Math.min((int) (currentDelay * config.getBackoffMultiplier()), config.getMaxDelayMs());
                    log.info("📊 [POLLING-BACKOFF] Attempt: {} | CurrentDelay: {}ms | NextDelay: {}ms (multiplier: {}x, max: {}ms)",
                            attempt, currentDelay, nextDelay, config.getBackoffMultiplier(), config.getMaxDelayMs());
                    currentDelay = nextDelay;
                }

            } catch (Exception e) {
                log.error("Erro durante polling (attempt {}): protocolo={}", attempt, protocolo, e);
                // Continuar tentando mesmo em caso de erro
            }
        }

        // Timeout - não localizou após maxAttempts tentativas
        long duration = System.currentTimeMillis() - startTime;
        log.error("❌ [POLLING-TIMEOUT] Protocolo: {} | Comando: {} | TotalAttempts: {} | TotalDuration: {}ms | ConfigUsed: [initialDelay={}ms, maxDelay={}ms, backoffMultiplier={}, maxAttempts={}]",
                protocolo, commandName, config.getMaxAttempts(), duration,
                config.getInitialDelayMs(), config.getMaxDelayMs(), config.getBackoffMultiplier(), config.getMaxAttempts());

        throw new PollingTimeoutException(
                String.format("Timeout aguardando localização de aggregateId. " +
                                "Protocolo: %s, Comando: %s, Tentativas: %d, Duração: %dms. " +
                                "Verifique se o comando foi processado corretamente pelo Maestro e persistence-crs.",
                        protocolo, commandName, config.getMaxAttempts(), duration)
        );
    }

    /**
     * Exceção customizada para timeout de polling.
     */
    public static class PollingTimeoutException extends RuntimeException {
        public PollingTimeoutException(String message) {
            super(message);
        }
    }
}
