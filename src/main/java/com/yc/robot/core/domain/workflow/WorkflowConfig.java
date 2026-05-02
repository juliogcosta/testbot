package com.yc.robot.core.domain.workflow;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Configurações de execução de um workflow.
 *
 * Define comportamentos como:
 * - Parar ou continuar em caso de erro
 * - Execução paralela ou sequencial
 * - Número de agregados a criar (teste de carga)
 * - Coleta de métricas
 * - Delays entre comandos (throttling)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowConfig {

	/**
	 * Parar workflow se algum step falhar?
	 * - true: Para na primeira falha
	 * - false: Continua executando próximos steps (marca como SKIPPED se dependência falhou)
	 *
	 * Default: true
	 */
	@Builder.Default
	private Boolean stopOnError = true;

	/**
	 * Executar steps em paralelo (quando possível)?
	 * - true: Executa steps sem dependências em threads separadas
	 * - false: Executa steps sequencialmente na ordem declarada
	 *
	 * Default: false
	 * NOTA: Implementado no CICLO 7
	 */
	@Builder.Default
	private Boolean parallelExecution = false;

	/**
	 * Número máximo de threads paralelas (se parallelExecution=true).
	 *
	 * Default: 5
	 * NOTA: Implementado no CICLO 7
	 */
	@Builder.Default
	private Integer maxParallelThreads = 5;

	/**
	 * Coletar métricas detalhadas durante execução?
	 * - true: Coleta tempos, tamanhos de dados, retries, etc.
	 * - false: Coleta apenas métricas básicas (total duration, success rate)
	 *
	 * Default: true
	 * NOTA: Implementado no CICLO 5
	 */
	@Builder.Default
	private Boolean collectMetrics = true;

	/**
	 * Quantos agregados criar para teste de carga?
	 * - 1: Executa workflow uma vez (modo normal)
	 * - N > 1: Cria N agregados e executa workflow completo para cada um
	 *
	 * Default: 1
	 * NOTA: Implementado no CICLO 4
	 */
	@Builder.Default
	private Integer aggregateCount = 1;

	/**
	 * Delay em milissegundos entre execução de comandos (throttling).
	 * Útil para evitar sobrecarga no persistence-crs.
	 *
	 * Default: 0 (sem delay)
	 */
	@Builder.Default
	private Integer delayBetweenCommands = 0;

	/**
	 * Executar rollback automático em caso de falha?
	 * - true: Reverte comandos executados usando comandos reversos (ex: cancelar)
	 * - false: Deixa agregados no estado atual
	 *
	 * Default: false
	 * NOTA: Planejado para CICLO 6
	 */
	@Builder.Default
	private Boolean rollbackOnError = false;

	/**
	 * Modo de execução do workflow.
	 * - "direct": Execução direta via persistence-crs (modo padrão, CICLO 2-7)
	 * - "maestro": Execução via motor BPMN Maestro (CICLO 8)
	 *
	 * Default: "direct"
	 * NOTA: Implementado no CICLO 8
	 */
	@Builder.Default
	private String executionMode = "direct";
}
