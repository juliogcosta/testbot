package com.yc.robot.core.service;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * Contexto de execução propagado via ThreadLocal.
 *
 * Permite que informações de workflow/step sejam acessadas durante execução de
 * requisições HTTP, possibilitando rastreamento completo mesmo quando chamadas
 * passam por múltiplas camadas (executors → clients → WebClient).
 *
 * Uso típico:
 * 1. Executor seta contexto antes de executar comando:
 *    ExecutionContext.set(executionId, stepId, boundedContext, ...);
 *
 * 2. HttpRequestTrackerFilter acessa contexto durante interceptação:
 *    ExecutionContext.Context ctx = ExecutionContext.get();
 *
 * 3. Executor limpa contexto após conclusão:
 *    ExecutionContext.clear();
 *
 * IMPORTANTE: Sempre chamar clear() em finally para evitar memory leaks.
 *
 * CICLO 10: Métricas HTTP Detalhadas
 */
public class ExecutionContext {

	private static final ThreadLocal<Context> context = ThreadLocal.withInitial(() -> null);

	/**
	 * Define contexto de execução para thread atual.
	 *
	 * @param executionId ID da execução de workflow
	 * @param stepId ID do step
	 * @param boundedContext Bounded context (ex: "assistencia")
	 * @param aggregateName Nome do agregado (ex: "atendimento")
	 * @param commandName Nome do comando (ex: "solicitar")
	 * @param tenantId Tenant ID
	 */
	public static void set(String executionId, Integer stepId,
	                       String boundedContext, String aggregateName,
	                       String commandName, String tenantId) {
		context.set(new Context(executionId, stepId, boundedContext,
				aggregateName, commandName, tenantId, null, null, null));
	}

	/**
	 * Define contexto de execução incluindo toElement (para Maestro).
	 *
	 * @param executionId ID da execução de workflow
	 * @param stepId ID do step
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @param tenantId Tenant ID
	 * @param toElement Elemento BPMN (apenas Maestro)
	 */
	public static void set(String executionId, Integer stepId,
	                       String boundedContext, String aggregateName,
	                       String commandName, String tenantId,
	                       String toElement) {
		context.set(new Context(executionId, stepId, boundedContext,
				aggregateName, commandName, tenantId, toElement, null, null));
	}

	/**
	 * Define contexto de execução incluindo phaseIndex (para Timeline Batch).
	 *
	 * @param executionId ID da execução de workflow
	 * @param stepId ID do step
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @param tenantId Tenant ID
	 * @param toElement Elemento BPMN (apenas Maestro)
	 * @param phaseIndex Índice da fase da timeline (0, 1, 2, ...)
	 */
	public static void set(String executionId, Integer stepId,
	                       String boundedContext, String aggregateName,
	                       String commandName, String tenantId,
	                       String toElement, Integer phaseIndex) {
		context.set(new Context(executionId, stepId, boundedContext,
				aggregateName, commandName, tenantId, toElement, phaseIndex, null));
	}


	/**
	 * Define contexto de execução incluindo phaseIndex e phaseName (para Timeline Batch).
	 *
	 * @param executionId ID da execução de workflow
	 * @param stepId ID do step
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param commandName Nome do comando
	 * @param tenantId Tenant ID
	 * @param toElement Elemento BPMN (apenas Maestro)
	 * @param phaseIndex Índice da fase da timeline (0, 1, 2, ...)
	 * @param phaseName Nome da fase da timeline
	 */
	public static void set(String executionId, Integer stepId,
	                       String boundedContext, String aggregateName,
	                       String commandName, String tenantId,
	                       String toElement, Integer phaseIndex, String phaseName) {
		context.set(new Context(executionId, stepId, boundedContext,
				aggregateName, commandName, tenantId, toElement, phaseIndex, phaseName));
	}
	/**
	 * Retorna contexto de execução da thread atual.
	 *
	 * @return Context ou null se não houver contexto definido
	 */
	public static Context get() {
		return context.get();
	}

	/**
	 * Define phaseIndex no contexto atual (para Timeline Batch).
	 * Útil quando o contexto já foi setado por um executor e queremos adicionar phaseIndex.
	 *
	 * @param phaseIndex Índice da fase (0, 1, 2, ...)
	 */
	public static void setPhaseIndex(Integer phaseIndex) {
		Context ctx = context.get();
		if (ctx != null) {
			// Criar novo contexto com phaseIndex atualizado
			context.set(new Context(
				ctx.getExecutionId(),
				ctx.getStepId(),
				ctx.getBoundedContext(),
				ctx.getAggregateName(),
				ctx.getCommandName(),
				ctx.getTenantId(),
				ctx.getToElement(),
				phaseIndex,
				ctx.getPhaseName()
			));
		}
	}

	/**
	 * Limpa contexto de execução da thread atual.
	 *
	 * IMPORTANTE: Sempre chamar em finally para evitar memory leaks!
	 */
	public static void clear() {
		context.remove();
	}

	/**
	 * Dados do contexto de execução.
	 */
	@Data
	@AllArgsConstructor
	public static class Context {
		/**
		 * ID da execução de workflow.
		 */
		private String executionId;

		/**
		 * ID do step dentro do workflow.
		 */
		private Integer stepId;

		/**
		 * Bounded context do comando.
		 * Exemplo: "assistencia", "vendas"
		 */
		private String boundedContext;

		/**
		 * Nome do agregado.
		 * Exemplo: "atendimento", "pedido"
		 */
		private String aggregateName;

		/**
		 * Nome do comando sendo executado.
		 * Exemplo: "solicitar", "ajustar", "confirmar"
		 */
		private String commandName;

		/**
		 * Tenant ID.
		 */
		private String tenantId;

		/**
		 * Elemento BPMN (apenas para Maestro).
		 * Formato: {Pool}.{Lane}.{ElementType}.{ElementName}
		 * null para comandos diretos (persistence-crs).
		 */
		private String toElement;

		/**
		 * Índice da fase da timeline batch (0, 1, 2, ...).
		 * null se não for parte de timeline batch.
		 */
		private Integer phaseIndex;
		private String phaseName;
	}
}
