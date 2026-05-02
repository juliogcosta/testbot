package com.yc.robot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * Configurações de polling para localização de aggregateId após comandos via Maestro.
 *
 * Suporta configuração global (padrão) e configuração específica por comando.
 *
 * Exemplo de uso em application.yml:
 * <pre>
 * robot:
 *   maestro:
 *     polling:
 *       initial-delay-ms: 500
 *       max-delay-ms: 2000
 *       backoff-multiplier: 2.0
 *       max-attempts: 20
 *       commands:
 *         finalizar:
 *           initial-delay-ms: 1000
 *           max-attempts: 8
 *         solicitar:
 *           initial-delay-ms: 300
 *           max-attempts: 15
 * </pre>
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "robot.maestro.polling")
public class PollingProperties {

    /**
     * Delay inicial em milissegundos (padrão para todos os comandos).
     */
    private int initialDelayMs = 500;

    /**
     * Delay máximo em milissegundos (padrão para todos os comandos).
     */
    private int maxDelayMs = 2000;

    /**
     * Multiplicador de backoff exponencial (padrão para todos os comandos).
     */
    private double backoffMultiplier = 2.0;

    /**
     * Número máximo de tentativas (padrão para todos os comandos).
     */
    private int maxAttempts = 20;

    /**
     * Configurações específicas por comando.
     * Chave = nome do comando (ex: "solicitar", "finalizar")
     * Valor = configuração customizada
     */
    private Map<String, CommandPollingConfig> commands = new HashMap<>();

    /**
     * Retorna configuração de polling para um comando específico.
     *
     * Se comando tem configuração customizada, retorna ela.
     * Caso contrário, retorna configuração padrão.
     *
     * @param commandName Nome do comando (ex: "solicitar")
     * @return Configuração de polling (customizada ou padrão)
     */
    public CommandPollingConfig getConfigForCommand(String commandName) {
        if (commandName != null && commands.containsKey(commandName)) {
            CommandPollingConfig customConfig = commands.get(commandName);
            // Preencher valores não especificados com padrões
            return CommandPollingConfig.builder()
                    .initialDelayMs(customConfig.getInitialDelayMs() != null ? customConfig.getInitialDelayMs() : initialDelayMs)
                    .maxDelayMs(customConfig.getMaxDelayMs() != null ? customConfig.getMaxDelayMs() : maxDelayMs)
                    .backoffMultiplier(customConfig.getBackoffMultiplier() != null ? customConfig.getBackoffMultiplier() : backoffMultiplier)
                    .maxAttempts(customConfig.getMaxAttempts() != null ? customConfig.getMaxAttempts() : maxAttempts)
                    .build();
        }

        // Retornar configuração padrão
        return CommandPollingConfig.builder()
                .initialDelayMs(initialDelayMs)
                .maxDelayMs(maxDelayMs)
                .backoffMultiplier(backoffMultiplier)
                .maxAttempts(maxAttempts)
                .build();
    }

    /**
     * Configuração de polling específica de um comando.
     */
    @Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class CommandPollingConfig {
        private Integer initialDelayMs;
        private Integer maxDelayMs;
        private Double backoffMultiplier;
        private Integer maxAttempts;
    }
}
