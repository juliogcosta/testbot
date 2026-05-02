package com.yc.robot.core.domain.workflow;

import java.util.List;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Definição de um workflow (submetido pelo usuário via JSON).
 *
 * Representa o plano de execução de uma sequência de comandos CQRS.
 *
 * Exemplo de JSON:
 * {
 *   "workflowName": "teste-fluxo-completo",
 *   "description": "Executa fluxo completo: solicitar -> ajustar -> confirmar -> finalizar",
 *   "tenantId": "uuid",
 *   "config": {...},
 *   "overrides": {...},
 *   "steps": [...]
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Workflow {

	/**
	 * Nome identificador do workflow (para logs e relatórios).
	 * Exemplo: "teste-fluxo-atendimento-completo"
	 */
	private String workflowName;

	/**
	 * Descrição do workflow (opcional).
	 */
	private String description;

	/**
	 * Tenant ID para execução dos comandos.
	 * Obrigatório.
	 */
	private String tenantId;

	/**
	 * Tenant PID (BPMN specification identifier).
	 * Usado no header X-Tenant-PID nas chamadas ao Maestro.
	 *
	 * IMPORTANTE:
	 * - Obrigatório se config.executionMode = "maestro"
	 * - Não usado se config.executionMode = "direct"
	 *
	 * NOTA: Implementado no CICLO 8
	 */
	private String tenantPid;

	/**
	 * Configurações de execução do workflow.
	 * Se não fornecido, usa valores default (WorkflowConfig.builder().build()).
	 */
	@Builder.Default
	private WorkflowConfig config = WorkflowConfig.builder().build();

	/**
	 * Overrides globais aplicados a TODOS os steps.
	 * Map representa estrutura de override (similar a CommandAttributeOverride).
	 *
	 * NOTA: Discussão sobre merge com step-specific overrides será feita posteriormente.
	 * Por enquanto, usamos apenas overrides globais.
	 *
	 * Exemplo:
	 * {
	 *   "cliente": {
	 *     "_isReference": true,
	 *     "id": 3
	 *   },
	 *   "servico": {
	 *     "_isReference": false,
	 *     "id": 1,
	 *     "nome": "Reboque Pesado"
	 *   }
	 * }
	 */
	private Map<String, Object> overrides;

	/**
	 * Lista de steps a executar.
	 * Ordem de declaração pode não ser ordem de execução (depende de "dependsOn").
	 */
	private List<WorkflowStep> steps;
}
