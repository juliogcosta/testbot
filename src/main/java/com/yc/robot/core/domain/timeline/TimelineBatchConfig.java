package com.yc.robot.core.domain.timeline;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Configuração de uma timeline de batches.
 *
 * Define múltiplas fases de execução de workflows, onde cada fase:
 * - Começa após um tempo específico (startAfterMinutes)
 * - Dura um tempo específico (durationMinutes)
 * - Executa um plano de workflows (múltiplos cenários)
 * - Aguarda conclusão antes de iniciar a próxima fase
 *
 * Exemplo:
 * phases:
 *   - Fase 1: 0min → 2min (carga leve: 10 workflows)
 *   - Fase 2: 2min → 5min (carga média: 30 workflows)
 *   - Fase 3: 5min → 10min (carga pesada: 100 workflows)
 *
 * CICLO 11 - Timeline Batch Executor
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TimelineBatchConfig {

	/**
	 * Lista de fases da timeline (executadas sequencialmente).
	 */
	private List<TimelinePhase> phases;

	/**
	 * Randomizar ordem de execução de workflows DENTRO de cada fase.
	 *
	 * Default: true
	 *
	 * Se true: workflows são embaralhados antes de serem disparados
	 * Se false: workflows executam na ordem original (cenário1, cenário2, ...)
	 */
	private Boolean randomizeOrder;

	/**
	 * Estratégia de distribuição de workflows ao longo do tempo.
	 *
	 * Valores aceitos:
	 * - "uniform": Distribuição uniforme (delay fixo entre workflows)
	 * - "poisson": Distribuição de Poisson (mais realista, com variação)
	 *
	 * Default: "uniform"
	 *
	 * NOTA: CICLO 11 implementa apenas "uniform". "poisson" será implementado em ciclos futuros.
	 */
	private String distributionStrategy;
}
