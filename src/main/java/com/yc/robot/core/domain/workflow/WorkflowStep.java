package com.yc.robot.core.domain.workflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Definição de um step em um workflow.
 *
 * Suporta dois tipos de steps:
 * 1. CQRS Command: Execução de comandos CQRS via CommandExecutor
 * 2. Entity Creation: Criação de entidades via EntityController/EcomEntityController
 *
 * Exemplos:
 *
 * CQRS Command:
 * {
 *   "stepId": 1,
 *   "stepType": "cqrs-command",
 *   "commandName": "solicitar",
 *   "virtualIdRef": "atendimento_1",
 *   "mode": "auto",
 *   "overrides": {...},
 *   "dependsOn": [],
 *   "description": "Criar novo atendimento"
 * }
 *
 * Entity Creation:
 * {
 *   "stepId": 2,
 *   "stepType": "entity-create",
 *   "entityName": "cliente",
 *   "mode": "auto",
 *   "payload": {"nome": "João Silva", "cpf": "12345678900"},
 *   "dependsOn": [],
 *   "description": "Criar cliente"
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkflowStep {

	/**
	 * ID único do step dentro do workflow (usado para dependências).
	 * Exemplo: 1, 2, 3...
	 */
	private Integer stepId;

	/**
	 * Tipo do step - determina como o step será executado.
	 *
	 * Valores possíveis:
	 * - "cqrs-command": Executa comando CQRS via CommandExecutor (default)
	 * - "entity-create": Cria entidade via EntityController ou EcomEntityController
	 *
	 * Default: "cqrs-command" (compatibilidade retroativa)
	 *
	 * Roteamento condicional (entity-create):
	 * - Se robot.ecom-atendimento.enabled = false → EntityController (persistence-crs)
	 * - Se robot.ecom-atendimento.enabled = true → EcomEntityController (ecom.suporte)
	 */
	@Builder.Default
	private String stepType = "cqrs-command";

	/**
	 * Nome do comando a executar (ex: "solicitar", "ajustar", "confirmar").
	 *
	 * Aplicável apenas quando stepType="cqrs-command".
	 * Ignorado quando stepType="entity-create".
	 */
	private String commandName;

	/**
	 * Nome da entidade a criar (ex: "cliente", "prestador", "servico", "veiculo").
	 *
	 * Aplicável apenas quando stepType="entity-create".
	 * Ignorado quando stepType="cqrs-command".
	 *
	 * Valores aceitos (ambos modos - persistence-crs e ecom.suporte):
	 * - "cliente" / "clientes"
	 * - "prestador" / "prestadores"
	 * - "servico" / "servicos"
	 * - "servicodeprestador"
	 * - "veiculo" / "veiculos"
	 */
	private String entityName;

	/**
	 * Referência lógica ao virtual ID do agregado.
	 * Será mapeado para virtualId real durante execução.
	 *
	 * Exemplos:
	 * - "atendimento_1" → virtualId específico
	 * - "atendimento_*" → todos agregados com prefixo (wildcard - CICLO 7)
	 *
	 * Aplicável apenas quando stepType="cqrs-command".
	 * Para stepType="entity-create", virtualId é gerado automaticamente.
	 */
	private String virtualIdRef;

	/**
	 * Modo de geração de payload: "auto" ou "manual".
	 * - auto: DataGenerator gera payload automaticamente
	 * - manual: Usa payload fornecido em "payload" field
	 *
	 * Default: "auto"
	 */
	@Builder.Default
	private String mode = "auto";

	/**
	 * Payload manual (se mode="manual").
	 * Map representa JSON de payload do comando.
	 *
	 * Ignorado se mode="auto".
	 */
	private Map<String, Object> payload;

	/**
	 * Overrides específicos deste step (sobrescreve overrides globais do workflow).
	 * Map representa estrutura de override (similar a CommandAttributeOverride).
	 *
	 * NOTA: Por enquanto (CICLO 1-2), usamos apenas overrides globais.
	 * Implementação de merge (global + step) será discutida posteriormente.
	 */
	private Map<String, Object> overrides;

	/**
	 * Lista de stepIds dos quais este step depende.
	 * Step só será executado após todos dependsOn completarem com sucesso.
	 *
	 * Exemplo: [1, 2] → aguarda steps 1 e 2
	 * Default: [] (sem dependências)
	 */
	@Builder.Default
	private List<Integer> dependsOn = List.of();

	/**
	 * Aguardar consistência eventual antes de executar próximo step?
	 * - true: Aguarda consistency validation completar
	 * - false: Executa imediatamente
	 *
	 * Default: true
	 */
	@Builder.Default
	private Boolean waitForConsistency = true;

	/**
	 * Descrição do step (para logs e relatórios).
	 * Opcional.
	 */
	private String description;

	/**
	 * Status esperados do Maestro que indicam sucesso.
	 *
	 * Valores possíveis:
	 * - "COMPLETED": Comando processado, processo avançou (padrão)
	 * - "WAITING_EVENT": Comando aceito, processo aguardando evento (BPMN intermediate catch events)
	 * - "PENDING_DATA_ID": Criação assíncrona (apenas comandos de criação)
	 *
	 * Default: ["COMPLETED"]
	 *
	 * Exemplo:
	 * - startEvent: ["COMPLETED"]
	 * - intermediateCatchEvent: ["COMPLETED", "WAITING_EVENT"]
	 *
	 * NOTA: Campo aplicável apenas quando executionMode="maestro".
	 * Ignorado quando executionMode="direct".
	 *
	 * CICLO 8 - Maestro Integration
	 */
	@Builder.Default
	private List<String> expectedStatus = List.of("COMPLETED");

	/**
	 * Estado esperado do campo "status" do agregado após execução bem-sucedida deste comando.
	 *
	 * Exemplo:
	 * - comando "solicitar" → aggregateState: "solicitado"
	 * - comando "ajustar" → aggregateState: "ajustado"
	 * - comando "confirmar" → aggregateState: "confirmado"
	 *
	 * Usado por EventualConsistencyValidator para aguardar propagação do estado:
	 * - Write model (persistence-crs) com status = aggregateState
	 * - Read model (persistence-q) com status = aggregateState
	 *
	 * Opcional (null = não validar estado do agregado).
	 *
	 * CICLO 14 - Aguardar transição de estado do agregado
	 */
	private String aggregateState;
}
