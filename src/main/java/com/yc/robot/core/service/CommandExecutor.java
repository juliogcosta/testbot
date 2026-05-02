package com.yc.robot.core.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.yc.robot.adapter.outbound.command.CommandClient;
import com.yc.robot.adapter.outbound.command.CommandClientFactory;
import com.yc.robot.core.domain.client.CommandResponse;
import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.exception.ConsistencyTimeoutException;
import com.yc.robot.core.generator.PayloadBuilder;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.repository.VirtualAggregateRepository;
import com.yc.robot.core.validator.EventualConsistencyValidator;
import com.yc.robot.core.validator.StateValidator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Orquestrador de execução de comandos CQRS.
 *
 * Fluxo completo:
 * 1. Validar especificações carregadas
 * 2. Obter CommandSpec e AggregateSpec
 * 3. Se comando de transição → validar estado atual (StateValidator)
 * 4. Gerar payload (PayloadBuilder + DataGenerator)
 * 5. Executar comando (CommandClient via factory)
 * 6. Capturar aggregateId retornado
 * 7. Registrar mapeamento virtualId → aggregateId (VirtualAggregateRepository)
 * 8. Retornar resultado
 *
 * IMPORTANTE: 100% genérico - funciona com qualquer comando/agregado.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommandExecutor {

	private final SpecificationService specService;
	private final PayloadBuilder payloadBuilder;
	private final StateValidator stateValidator;
	private final EventualConsistencyValidator consistencyValidator;
	private final CommandClientFactory commandClientFactory;
	private final VirtualAggregateRepository virtualAggregateRepository;

	/**
	 * Executa comando CQRS (geração automática de payload).
	 *
	 * @param virtualId ID virtual do agregado (1, 2, 3...)
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @param context Contexto de geração (tenantId, aggregateFQN, references, etc.)
	 * @param dryRun Se true, gera payload mas NÃO executa comando (preview mode)
	 * @return Resultado da execução (aggregateId, status, dados do evento)
	 * @throws IllegalStateException se especificações não carregadas ou comando falhar
	 */
	public Map<String, Object> executeCommand(int virtualId, String commandName, GenerationContext context, boolean dryRun) {
		log.info("Executando comando '{}' (virtualId={}, dryRun={})", commandName, virtualId, dryRun);

		// 1. Validar especificações carregadas
		if (!specService.isLoaded()) {
			throw new IllegalStateException("Especificações não carregadas. Use POST /specs/load primeiro.");
		}

		// 2. Obter CommandSpec e AggregateSpec
		CommandSpec cmdSpec = specService.getCommandSpec(commandName);
		if (cmdSpec == null) {
			throw new IllegalStateException("Comando não encontrado: " + commandName);
		}

		AggregateSpecification aggSpec = specService.getCurrentSpec();

		// INVESTIGAÇÃO: Log detalhado para rastrear fluxo de criação vs transição
		log.info("========== INVESTIGAÇÃO FLUXO ==========");
		log.info("Comando: {}", commandName);
		log.info("VirtualId: {}", virtualId);
		log.info("CommandSpec.fromState: {}", cmdSpec.getFromState());
		log.info("CommandSpec.endState: {}", cmdSpec.getEndState());
		boolean isCreation = stateValidator.isCreationCommand(cmdSpec);
		log.info("StateValidator.isCreationCommand(): {}", isCreation);
		log.info("==========================================");

		// 3. Validar consistência eventual e transição de estado (se não for comando de criação)
		Map<String, Object> currentAggregateState = null;
		if (!stateValidator.isCreationCommand(cmdSpec)) {
			log.debug("Comando de transição - validando consistência eventual e transição de estado...");

			// 3.1. Resolver aggregateId
			String aggregateId = virtualAggregateRepository.getAggregateId(virtualId);
			if (aggregateId == null) {
				throw new IllegalStateException(
						"VirtualId não encontrado: " + virtualId + ". Execute um comando de criação primeiro.");
			}

			// 3.2. Aguardar consistência eventual (write model vs read model)
			try {
				currentAggregateState = consistencyValidator.waitForConsistency(
						aggregateId,
						aggSpec.getBoundedContextName(),
						aggSpec.getAggregateType(),
						context.getTenantId(),
						null);

				log.info("Consistência eventual confirmada: virtualId={}, aggregateId={}", virtualId, aggregateId);
				log.debug("Campos no estado atual: {}", currentAggregateState.keySet());

			} catch (ConsistencyTimeoutException e) {
				log.error("Timeout aguardando consistência eventual: {}", e.getMessage(), e);
				throw new IllegalStateException(
						"Timeout aguardando consistência entre write model e read model. " +
								"Tente novamente em alguns segundos. Detalhes: " + e.getMessage(), e);
			}

			// 3.3. Validar transição de estado (usando estado já buscado)
			stateValidator.validateTransition(cmdSpec, currentAggregateState);

		} else {
			log.info("✅ Comando de CRIAÇÃO detectado - PULANDO validação de consistência eventual");
			log.debug("Comando de criação - não requer validação de estado");
		}

		// 4. Atualizar contexto com estado atual do agregado (se disponível)
		if (currentAggregateState != null) {
			context = GenerationContext.builder()
					.virtualId(context.getVirtualId())
					.seed(context.getSeed())
					.commandName(context.getCommandName())
					.tenantId(context.getTenantId())
					.aggregateFullyQualifiedName(context.getAggregateFullyQualifiedName())
					.orgName(context.getOrgName())
					.projectName(context.getProjectName())
					.boundedContext(context.getBoundedContext())
					.aggregateName(context.getAggregateName())
					.currentAggregateState(currentAggregateState)
					.userProvidedData(context.getUserProvidedData())
					.references(context.getReferences())
					.strictMode(context.isStrictMode())
					.deterministicMode(context.isDeterministicMode())
					.build();

			log.info("Contexto atualizado com estado atual do agregado");
		}

		// 5. Gerar payload
		log.info("Gerando payload para comando '{}'...", commandName);
		String payloadJson = payloadBuilder.buildCommandPayload(cmdSpec, commandName, context);

		// 6. Executar comando no persistence-crs (ou pular se dryRun)
		String boundedContext = aggSpec.getBoundedContextName();
		String aggregateName = aggSpec.getAggregateType();
		String aggregateId;

		if (!dryRun) {
			log.info("Enviando comando para write model (CommandClient)...");

		// CICLO 10: Setar contexto para rastreamento HTTP (se ainda não setado por WorkflowExecutor)
		ExecutionContext.Context ctx = ExecutionContext.get();
		boolean contextSetByWorkflow = ctx != null && ctx.getExecutionId() != null;
		if (!contextSetByWorkflow) {
			ExecutionContext.set(null, null, boundedContext, aggregateName, commandName, context.getTenantId());
		}

		try {
			CommandClient commandClient = commandClientFactory.getClient(boundedContext, aggregateName);
			CommandResponse response = commandClient.executeCommand(
					boundedContext,
					aggregateName,
					commandName,
					payloadJson,
					context.getTenantId());
			aggregateId = response.getAggregateId();
		} finally {
			// Limpar contexto APENAS se foi setado por este método (não por WorkflowExecutor)
			if (!contextSetByWorkflow) {
				ExecutionContext.clear();
			}
		}

			// 7. Registrar mapeamento virtualId → aggregateId
			virtualAggregateRepository.registerMapping(virtualId, aggregateId);
		} else {
			log.info("DRY-RUN: Pulando envio para persistence-crs (preview mode)");
			// Obter aggregateId do mapeamento (se comando de transição) ou usar placeholder
			aggregateId = virtualAggregateRepository.getAggregateId(virtualId);
			if (aggregateId == null) {
				aggregateId = "DRY-RUN-PREVIEW-NO-ID"; // Comando de criação em preview
			}
		}

		// 8. Construir resultado
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dryRun", dryRun);
		result.put("virtualId", virtualId);
		result.put("aggregateId", aggregateId);
		result.put("commandName", commandName);
		result.put("boundedContext", boundedContext);
		result.put("aggregateName", aggregateName);
		result.put("status", "SUCCESS");
		result.put("endState", cmdSpec.getEndState());

		// Incluir payload gerado (útil para preview) - parsear para Map para melhor legibilidade
		if (dryRun) {
			try {
				com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
				@SuppressWarnings("unchecked")
				Map<String, Object> payloadMap = mapper.readValue(payloadJson, Map.class);
				result.put("payload", payloadMap);
			} catch (Exception e) {
				log.warn("Erro ao parsear payload JSON para Map: {}", e.getMessage());
				result.put("payloadJson", payloadJson); // Fallback para string
			}
		}

		if (dryRun) {
			log.info("Comando preview gerado com sucesso: virtualId={}, endState={}",
					virtualId, cmdSpec.getEndState());
		} else {
			log.info("Comando executado com sucesso: virtualId={}, aggregateId={}, endState={}",
					virtualId, aggregateId, cmdSpec.getEndState());
		}

		return result;
	}

	/**
	 * Executa comando CQRS (geração automática de payload) - compatibilidade retroativa.
	 *
	 * @param virtualId ID virtual do agregado (1, 2, 3...)
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @param context Contexto de geração (tenantId, aggregateFQN, references, etc.)
	 * @return Resultado da execução (aggregateId, status, dados do evento)
	 * @throws IllegalStateException se especificações não carregadas ou comando falhar
	 */
	public Map<String, Object> executeCommand(int virtualId, String commandName, GenerationContext context) {
		return executeCommand(virtualId, commandName, context, false);
	}

	/**
	 * Executa comando CQRS com payload manual.
	 *
	 * @param virtualId ID virtual do agregado
	 * @param commandName Nome do comando
	 * @param manualPayload Payload fornecido pelo usuário
	 * @param context Contexto de geração (tenantId, etc.)
	 * @param dryRun Se true, gera payload mas NÃO executa comando (preview mode)
	 * @return Resultado da execução
	 * @throws IllegalStateException se especificações não carregadas ou comando falhar
	 */
	public Map<String, Object> executeCommandWithManualPayload(
			int virtualId,
			String commandName,
			Map<String, Object> manualPayload,
			GenerationContext context,
			boolean dryRun) {

		log.info("Executando comando '{}' com payload manual (virtualId={}, dryRun={})", commandName, virtualId, dryRun);

		// 1. Validar especificações carregadas
		if (!specService.isLoaded()) {
			throw new IllegalStateException("Especificações não carregadas. Use POST /specs/load primeiro.");
		}

		// 2. Obter CommandSpec e AggregateSpec
		CommandSpec cmdSpec = specService.getCommandSpec(commandName);
		if (cmdSpec == null) {
			throw new IllegalStateException("Comando não encontrado: " + commandName);
		}

		AggregateSpecification aggSpec = specService.getCurrentSpec();

		// 3. Validar transição de estado (se não for comando de criação)
		// NOTA: CommandExecutor com payload manual NÃO valida consistência eventual
		// (assume que usuário sabe o que está fazendo ao fornecer payload manualmente)
		if (!stateValidator.isCreationCommand(cmdSpec)) {
			log.debug("Comando de transição com payload manual - pulando validação de consistência eventual");
			log.warn("ATENÇÃO: Payload manual NÃO valida consistência eventual entre write/read models");
		}

		// 4. Construir payload (valida e completa se necessário)
		log.info("Construindo payload manual para comando '{}'...", commandName);
		String payloadJson = payloadBuilder.buildManualPayload(manualPayload, cmdSpec, context);

		// 5. Executar comando no persistence-crs (ou pular se dryRun)
		String boundedContext = aggSpec.getBoundedContextName();
		String aggregateName = aggSpec.getAggregateType();
		String aggregateId;

		if (!dryRun) {
			log.info("Enviando comando para write model (CommandClient)...");

		// CICLO 10: Setar contexto para rastreamento HTTP (se ainda não setado por WorkflowExecutor)
		ExecutionContext.Context ctx2 = ExecutionContext.get();
		boolean contextSetByWorkflow = ctx2 != null && ctx2.getExecutionId() != null;
		if (!contextSetByWorkflow) {
			ExecutionContext.set(null, null, boundedContext, aggregateName, commandName, context.getTenantId());
		}

		try {
			CommandClient commandClient = commandClientFactory.getClient(boundedContext, aggregateName);
			CommandResponse response = commandClient.executeCommand(
					boundedContext,
					aggregateName,
					commandName,
					payloadJson,
					context.getTenantId());
			aggregateId = response.getAggregateId();
		} finally {
			// Limpar contexto APENAS se foi setado por este método (não por WorkflowExecutor)
			if (!contextSetByWorkflow) {
				ExecutionContext.clear();
			}
		}

			// 6. Registrar mapeamento virtualId → aggregateId
			virtualAggregateRepository.registerMapping(virtualId, aggregateId);
		} else {
			log.info("DRY-RUN: Pulando envio para persistence-crs (preview mode)");
			// Obter aggregateId do mapeamento (se comando de transição) ou usar placeholder
			aggregateId = virtualAggregateRepository.getAggregateId(virtualId);
			if (aggregateId == null) {
				aggregateId = "DRY-RUN-PREVIEW-NO-ID"; // Comando de criação em preview
			}
		}

		// 7. Construir resultado
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dryRun", dryRun);
		result.put("virtualId", virtualId);
		result.put("aggregateId", aggregateId);
		result.put("commandName", commandName);
		result.put("boundedContext", boundedContext);
		result.put("aggregateName", aggregateName);
		result.put("status", "SUCCESS");
		result.put("endState", cmdSpec.getEndState());

		// Incluir payload gerado (útil para preview) - parsear para Map para melhor legibilidade
		if (dryRun) {
			try {
				com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
				@SuppressWarnings("unchecked")
				Map<String, Object> payloadMap = mapper.readValue(payloadJson, Map.class);
				result.put("payload", payloadMap);
			} catch (Exception e) {
				log.warn("Erro ao parsear payload JSON para Map: {}", e.getMessage());
				result.put("payloadJson", payloadJson); // Fallback para string
			}
		}

		if (dryRun) {
			log.info("Comando preview gerado com sucesso: virtualId={}, endState={}",
					virtualId, cmdSpec.getEndState());
		} else {
			log.info("Comando executado com sucesso: virtualId={}, aggregateId={}, endState={}",
					virtualId, aggregateId, cmdSpec.getEndState());
		}

		return result;
	}

	/**
	 * Executa comando CQRS com payload manual - compatibilidade retroativa.
	 *
	 * @param virtualId ID virtual do agregado
	 * @param commandName Nome do comando
	 * @param manualPayload Payload fornecido pelo usuário
	 * @param context Contexto de geração (tenantId, etc.)
	 * @return Resultado da execução
	 * @throws IllegalStateException se especificações não carregadas ou comando falhar
	 */
	public Map<String, Object> executeCommandWithManualPayload(
			int virtualId,
			String commandName,
			Map<String, Object> manualPayload,
			GenerationContext context) {
		return executeCommandWithManualPayload(virtualId, commandName, manualPayload, context, false);
	}

	/**
	 * Valida se comando pode ser executado (verifica pré-condições).
	 *
	 * @param virtualId ID virtual
	 * @param commandName Nome do comando
	 * @return true se pode executar
	 */
	public boolean canExecuteCommand(int virtualId, String commandName) {
		if (!specService.isLoaded()) {
			return false;
		}

		CommandSpec cmdSpec = specService.getCommandSpec(commandName);
		if (cmdSpec == null) {
			return false;
		}

		// Se comando de criação, sempre pode executar
		if (stateValidator.isCreationCommand(cmdSpec)) {
			return true;
		}

		// Se comando de transição, verificar se virtualId existe
		return stateValidator.hasVirtualId(virtualId);
	}
}
