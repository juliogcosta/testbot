package com.yc.robot.core.service.maestro;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.adapter.outbound.maestro.MaestroClient;
import com.yc.robot.core.domain.maestro.*;
import com.yc.robot.core.domain.spec.AggregateSpecification;
import com.yc.robot.core.domain.spec.CommandSpec;
import com.yc.robot.core.domain.workflow.*;
import com.yc.robot.core.generator.PayloadBuilder;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.repository.*;
import com.yc.robot.core.service.ExecutionContext;
import com.yc.robot.core.service.SpecificationService;
import com.yc.robot.core.validator.EventualConsistencyValidator;
import com.yc.robot.core.validator.StateValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Executor de workflows via Maestro (motor BPMN).
 *
 * IMPORTANTE: Este executor REUTILIZA componentes existentes do exp-robot:
 * - PayloadBuilder: Geração de payload (incluindo injeção de "id")
 * - EventualConsistencyValidator: Validação de consistência eventual
 * - StateValidator: Detecção de comando de criação/transição
 * - VirtualAggregateRepository: Mapeamento virtualId → aggregateId
 *
 * ZERO MODIFICAÇÕES em código existente.
 * CICLO 8 - FASE 5
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MaestroWorkflowExecutor {

    // Contador global de virtualIds (thread-safe) - similar ao WorkflowExecutor
    private final java.util.concurrent.atomic.AtomicInteger nextVirtualId = new java.util.concurrent.atomic.AtomicInteger(1);

    // Componentes REUTILIZADOS (existentes)
    private final SpecificationService specificationService;
    private final PayloadBuilder payloadBuilder;
    private final StateValidator stateValidator;
    private final EventualConsistencyValidator consistencyValidator;
    private final VirtualAggregateRepository virtualAggregateRepository;

    // Componentes NOVOS (CICLO 8)
    private final MaestroClient maestroClient;
    private final MaestroPayloadEnricher maestroPayloadEnricher;
    private final ProtocoloService protocoloService;
    private final AggregateCreationPoller aggregateCreationPoller;
    private final ProcessInstanceRepository processInstanceRepository;
    private final MaestroWorkflowMappingRepository maestroMappingRepository;

    private final ObjectMapper objectMapper;

    /**
     * Executa workflow via Maestro.
     *
     * @param execution WorkflowExecution já criado (status=PENDING)
     * @throws IllegalStateException se mapeamento Maestro não carregado ou erro na execução
     */
    public void executeSynchronous(WorkflowExecution execution) {
        Workflow workflow = execution.getWorkflow();
        log.info("Executando workflow via Maestro: workflowName={}, executionId={}, tenantPid={}",
                workflow.getWorkflowName(), execution.getExecutionId(), workflow.getTenantPid());

        try {
            // 1. Validar especificações CQRS carregadas
            if (!specificationService.isLoaded()) {
                throw new IllegalStateException("Especificações CQRS não carregadas. Use POST /specs/load primeiro.");
            }

            // 2. Validar e carregar mapeamento Maestro
            String tenantPid = workflow.getTenantPid();
            if (tenantPid == null || tenantPid.isBlank()) {
                throw new IllegalStateException("Campo 'tenantPid' obrigatório para execução via Maestro");
            }

            if (!maestroMappingRepository.isLoaded(tenantPid)) {
                throw new IllegalStateException(
                        String.format("Mapeamento Maestro não carregado para tenantPid=%s. " +
                                "Verifique se arquivo maestro-workflow-mappings-%s.json existe em ./data/", tenantPid, tenantPid)
                );
            }

            MaestroWorkflowMapping mapping = maestroMappingRepository.findByTenantPid(tenantPid);

            // 3. Atualizar status para RUNNING
            execution.setStatus(WorkflowStatus.RUNNING);
            execution.setStartTime(Instant.now());
            log.info("Workflow iniciado: executionId={}", execution.getExecutionId());

            // 4. Resolver virtualIdRefs → virtualIds (mesmo mecanismo do WorkflowExecutor)
            Map<String, Integer> virtualIdMap = resolveVirtualIdRefs(workflow);
            log.info("VirtualIdRefs resolvidos: {}", virtualIdMap);

            // 5. Executar steps sequencialmente (CICLO 7 parallelExecution será tratado depois)
            for (WorkflowStep step : workflow.getSteps()) {
                executeStepViaMaestro(step, workflow, execution, virtualIdMap, mapping);

                // Delay entre comandos (se configurado)
                if (workflow.getConfig().getDelayBetweenCommands() != null && workflow.getConfig().getDelayBetweenCommands() > 0) {
                    Thread.sleep(workflow.getConfig().getDelayBetweenCommands());
                }
            }

            // 6. Determinar status final
            execution.setEndTime(Instant.now());
            execution.setDurationMs(execution.getEndTime().toEpochMilli() - execution.getStartTime().toEpochMilli());

            long successCount = execution.getStepExecutions().stream().filter(s -> s.getStatus() == StepStatus.SUCCESS).count();
            long failedCount = execution.getStepExecutions().stream().filter(s -> s.getStatus() == StepStatus.FAILED).count();

            if (successCount == workflow.getSteps().size()) {
                execution.setStatus(WorkflowStatus.COMPLETED);
            } else if (failedCount == workflow.getSteps().size()) {
                execution.setStatus(WorkflowStatus.FAILED);
            } else {
                execution.setStatus(WorkflowStatus.PARTIAL);
            }

            log.info("Workflow finalizado: executionId={}, status={}, duration={}ms",
                    execution.getExecutionId(), execution.getStatus(), execution.getDurationMs());

        } catch (Exception e) {
            execution.setStatus(WorkflowStatus.FAILED);
            execution.setErrorMessage(e.getMessage());
            execution.setEndTime(Instant.now());
            if (execution.getStartTime() != null) {
                execution.setDurationMs(execution.getEndTime().toEpochMilli() - execution.getStartTime().toEpochMilli());
            }
            log.error("Erro ao executar workflow via Maestro: executionId={}", execution.getExecutionId(), e);
            throw new IllegalStateException("Erro ao executar workflow via Maestro: " + e.getMessage(), e);
        }
    }

    /**
     * Executa um step individual via Maestro.
     */
    private void executeStepViaMaestro(
            WorkflowStep step,
            Workflow workflow,
            WorkflowExecution execution,
            Map<String, Integer> virtualIdMap,
            MaestroWorkflowMapping mapping) throws Exception {

        log.info("🔷 ========== EXECUTANDO STEP {} ==========", step.getStepId());
        log.info("🔷 stepId: {}", step.getStepId());
        log.info("🔷 commandName: {}", step.getCommandName());
        log.info("🔷 virtualIdRef: {}", step.getVirtualIdRef());
        log.info("🔷 expectedStatus (BPMN): {}", step.getExpectedStatus());
        log.info("🔷 aggregateState (domínio esperado): {}", step.getAggregateState());
        log.info("🔷 dependsOn: {}", step.getDependsOn());

        Integer virtualId = virtualIdMap.get(step.getVirtualIdRef());
        if (virtualId == null) {
            throw new IllegalStateException("VirtualIdRef não resolvido: " + step.getVirtualIdRef());
        }

        StepExecution stepExecution = StepExecution.builder()
                .stepId(step.getStepId())
                .commandName(step.getCommandName())
                .virtualIdRef(step.getVirtualIdRef())
                .virtualId(virtualId)
                .status(StepStatus.RUNNING)
                .startTime(Instant.now())
                .build();

        execution.getStepExecutions().add(stepExecution);

        try {
            // 1. Buscar CommandSpec
            CommandSpec cmdSpec = specificationService.getCommandSpec(step.getCommandName());
            if (cmdSpec == null) {
                throw new IllegalStateException("Comando não encontrado: " + step.getCommandName());
            }

            // 2. Buscar toElement no mapeamento
            MaestroElementMapping element = mapping.findElementByCommandName(step.getCommandName());
            if (element == null) {
                throw new IllegalStateException(
                        String.format("toElement não encontrado para comando '%s' no mapeamento tenantPid=%s",
                                step.getCommandName(), workflow.getTenantPid())
                );
            }

            log.info("🔷 toElement que será enviado ao Maestro: {}", element.getToElement());

            // 3. Detectar comando de criação ou transição
            boolean isCreationCommand = stateValidator.isCreationCommand(cmdSpec);
            log.info("Comando identificado como: {}", isCreationCommand ? "CRIAÇÃO" : "TRANSIÇÃO");

            String aggregateId = null;
            Map<String, Object> payloadMap;

            MaestroResponse maestroResponse;
            if (isCreationCommand) {
                // === COMANDO DE CRIAÇÃO ===
                maestroResponse = executeCreationCommandViaMaestro(step, workflow, cmdSpec, element, virtualId, stepExecution, execution);
                stepExecution.setAggregateId(stepExecution.getAggregateId());

            } else {
                // === COMANDO DE TRANSIÇÃO ===
                maestroResponse = executeTransitionCommandViaMaestro(step, workflow, cmdSpec, element, virtualId, stepExecution, execution);
                stepExecution.setAggregateId(stepExecution.getAggregateId());
            }

            // CICLO 8: Capturar waitingFor (se presente)
            if (maestroResponse.getWaitingFor() != null && !maestroResponse.getWaitingFor().isEmpty()) {
                stepExecution.setWaitingFor(maestroResponse.getWaitingFor());
                log.info("Maestro retornou waitingFor={} para step={}",
                         maestroResponse.getWaitingFor(), step.getStepId());
            }

            // 4. Atualizar status do step
            stepExecution.setStatus(StepStatus.SUCCESS);
            stepExecution.setEndTime(Instant.now());
            stepExecution.setDurationMs(stepExecution.getEndTime().toEpochMilli() - stepExecution.getStartTime().toEpochMilli());

            log.info("Step executado com sucesso: stepId={}, aggregateId={}, duration={}ms",
                    step.getStepId(), aggregateId, stepExecution.getDurationMs());

        } catch (Exception e) {
            stepExecution.setStatus(StepStatus.FAILED);
            stepExecution.setErrorMessage(e.getMessage());
            stepExecution.setEndTime(Instant.now());
            stepExecution.setDurationMs(stepExecution.getEndTime().toEpochMilli() - stepExecution.getStartTime().toEpochMilli());

            log.error("Erro ao executar step: stepId={}, commandName={}", step.getStepId(), step.getCommandName(), e);

            // stopOnError?
            if (workflow.getConfig().getStopOnError() != null && workflow.getConfig().getStopOnError()) {
                throw e;
            }
        }
    }

    /**
     * Executa comando de CRIAÇÃO via Maestro.
     *
     * @return MaestroResponse completo (incluindo waitingFor se presente)
     */
    private MaestroResponse executeCreationCommandViaMaestro(
            WorkflowStep step,
            Workflow workflow,
            CommandSpec cmdSpec,
            MaestroElementMapping element,
            Integer virtualId,
            StepExecution stepExecution,
            WorkflowExecution execution) throws Exception {

        log.info("Executando comando de CRIAÇÃO via Maestro: commandName={}, toElement={}",
                step.getCommandName(), element.getToElement());

        // 1. Construir contexto de geração
        GenerationContext context = buildGenerationContext(step, workflow, virtualId, null);

        // 2. Gerar payload via PayloadBuilder (REUTILIZAR!)
        String payloadJson = payloadBuilder.buildCommandPayload(cmdSpec, step.getCommandName(), context);

        // 3. Parsear JSON → Map
        @SuppressWarnings("unchecked")
        Map<String, Object> payloadMap = objectMapper.readValue(payloadJson, Map.class);
        // Remover envelope do comando se existir
        if (payloadMap.containsKey(step.getCommandName())) {
            payloadMap = (Map<String, Object>) payloadMap.get(step.getCommandName());
        }

        // 4. Gerar protocolo e adicionar ao payload
        String protocolo = protocoloService.generateAndRegisterProtocolo(workflow.getTenantId());
        maestroPayloadEnricher.addProtocolo(payloadMap, protocolo);

        log.info("Protocolo gerado e adicionado: {}", protocolo);
        log.info("Payload gerado para CRIAÇÃO - campos: {}", payloadMap.keySet());
        log.info("Payload contém campo 'id'? {} (DEVE SER FALSE para comando de criação)",
                 payloadMap.containsKey("id"));

        // VALIDAÇÃO: Comando de criação NÃO deve ter campo "id"
        if (payloadMap.containsKey("id")) {
            log.warn("ATENÇÃO: Payload de comando de CRIAÇÃO contém campo 'id' - será ignorado pelo Maestro. " +
                     "CommandName={}, toElement={}", step.getCommandName(), element.getToElement());
        }

        // 5. Construir MaestroRequest
        MaestroRequest maestroRequest = maestroPayloadEnricher.buildMaestroRequest(
                element.getToElement(),
                payloadMap,
                null  // processInstance = null para comando de criação
        );

        // 6. Executar via MaestroClient

        // CICLO 10: Setar contexto para rastreamento HTTP
        String boundedContext = specificationService.getCurrentSpec().getBoundedContextName();
        String aggregateName = specificationService.getCurrentSpec().getAggregateType();

        // CICLO 11: Extrair phaseIndex e phaseName do WorkflowExecution (Timeline Batch)
        String executionId = execution.getExecutionId();
        Integer phaseIndex = execution.getPhaseIndex();
        String phaseName = execution.getPhaseName();

        if (phaseIndex != null) {
            // Contexto com phaseIndex (Timeline Batch)
            ExecutionContext.set(executionId, step.getStepId(), boundedContext, aggregateName,
                                step.getCommandName(), workflow.getTenantId(), element.getToElement(),
                                phaseIndex, phaseName);
        } else {
            // Contexto sem phaseIndex (workflow direto)
            ExecutionContext.set(executionId, step.getStepId(), boundedContext, aggregateName,
                                step.getCommandName(), workflow.getTenantId(), element.getToElement());
        }

        log.info("Enviando comando de CRIAÇÃO ao Maestro: stepId={}, commandName={}, toElement={}, protocolo={}, phaseIndex={}, phaseName={}",
                 step.getStepId(), step.getCommandName(), element.getToElement(), protocolo, phaseIndex, phaseName);

        long commandSentTimestamp = System.currentTimeMillis();
        log.info("⏰ [TIMING-MAESTRO-SEND] Protocolo: {} | Comando: {} | TimestampEnvio: {}",
                 protocolo, step.getCommandName(), commandSentTimestamp);

        MaestroResponse maestroResponse;
        try {
            maestroResponse = maestroClient.executeCommand(maestroRequest, workflow.getTenantPid());
        } finally {
            // Limpar contexto (evita memory leak)
            ExecutionContext.clear();
        }

        long commandResponseTimestamp = System.currentTimeMillis();
        log.info("⏰ [TIMING-MAESTRO-RESPONSE] Protocolo: {} | Comando: {} | TimestampResposta: {} | DuracaoMaestro: {}ms",
                 protocolo, step.getCommandName(), commandResponseTimestamp, (commandResponseTimestamp - commandSentTimestamp));

        // 7. Verificar resposta
        String maestroStatus = maestroResponse.getStatus();
        log.info("📥 MAESTRO RESPONDEU:");
        log.info("📥   status (BPMN): {}", maestroStatus);
        log.info("📥   expectedStatus: {}", step.getExpectedStatus());
        log.info("📥   processInstance: {}", maestroResponse.getProcessInstance());
        log.info("📥   statusCode: {}", maestroResponse.getStatusCode());
        log.info("📥   waitingFor: {}", maestroResponse.getWaitingFor());

        if (!isExpectedStatus(maestroStatus, step)) {
            throw new IllegalStateException(
                    String.format("Maestro retornou status inesperado para toElement '%s'. " +
                                 "Esperado: %s, Recebido: %s, Error: %s",
                            element.getToElement(), step.getExpectedStatus(), maestroStatus, maestroResponse.getError())
            );
        }

        // Log diferenciado para status não-COMPLETED
        if (!"COMPLETED".equals(maestroStatus)) {
            log.info("Comando de criação aceito com status não-padrão: status={}, toElement={}",
                     maestroStatus, element.getToElement());
        }

        // 8. Se processInstance == "PENDING_DATA_ID": Polling
        String aggregateId;
        if ("PENDING_DATA_ID".equals(maestroResponse.getProcessInstance())) {
            long pollingStartTimestamp = System.currentTimeMillis();
            long delayBeforePolling = pollingStartTimestamp - commandSentTimestamp;

            log.info("⏰ [TIMING-POLLING-START] Protocolo: {} | Comando: {} | TimestampInicioPolling: {} | DelayAposMaestroSend: {}ms | DelayAposMaestroResponse: {}ms",
                    protocolo, step.getCommandName(), pollingStartTimestamp, delayBeforePolling, (pollingStartTimestamp - commandResponseTimestamp));

            aggregateId = aggregateCreationPoller.pollUntilFound(protocolo, workflow.getTenantId(), step.getCommandName(), commandSentTimestamp);

            long pollingEndTimestamp = System.currentTimeMillis();
            log.info("⏰ [TIMING-POLLING-END] Protocolo: {} | Comando: {} | TimestampFimPolling: {} | DuracaoTotalPolling: {}ms | TempoTotalDesdeEnvio: {}ms",
                    protocolo, step.getCommandName(), pollingEndTimestamp, (pollingEndTimestamp - pollingStartTimestamp), (pollingEndTimestamp - commandSentTimestamp));

            // Linkar protocolo → aggregateId
            protocoloService.linkAggregateId(workflow.getTenantId(), protocolo, aggregateId);

        } else {
            // ProcessInstance retornou UUID diretamente
            aggregateId = maestroResponse.getProcessInstance();
            log.info("AggregateId retornado diretamente pelo Maestro: {}", aggregateId);
        }

        // 9. Registrar mapeamento virtualId → aggregateId
        virtualAggregateRepository.registerMapping(virtualId, aggregateId);

        // 10. Registrar ProcessInstance
        ProcessInstance processInstance = ProcessInstance.builder()
                .processInstanceId(aggregateId)
                .currentElement(element.getToElement())
                .tenantPid(workflow.getTenantPid())
                .virtualId(virtualId)
                .protocolo(protocolo)
                .aggregateId(aggregateId)
                .status("ACTIVE")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        processInstanceRepository.save(processInstance);

        // 11. Atualizar StepExecution com aggregateId
        stepExecution.setAggregateId(aggregateId);

        log.info("✅ Comando de criação executado com sucesso: aggregateId={}", aggregateId);
        log.info("🔷 ========== FIM STEP {} ==========", step.getStepId());

        return maestroResponse;
    }

    /**
     * Executa comando de TRANSIÇÃO via Maestro.
     *
     * @return MaestroResponse completo (incluindo waitingFor se presente)
     */
    private MaestroResponse executeTransitionCommandViaMaestro(
            WorkflowStep step,
            Workflow workflow,
            CommandSpec cmdSpec,
            MaestroElementMapping element,
            Integer virtualId,
            StepExecution stepExecution,
            WorkflowExecution execution) throws Exception {

        log.info("Executando comando de TRANSIÇÃO via Maestro: commandName={}, toElement={}",
                step.getCommandName(), element.getToElement());

        // 1. Buscar aggregateId do virtualId
        String aggregateId = virtualAggregateRepository.getAggregateId(virtualId);
        if (aggregateId == null) {
            throw new IllegalStateException(
                    String.format("VirtualId não encontrado: %d. Execute um comando de criação primeiro.", virtualId)
            );
        }

        // 2. Validar consistência eventual (REUTILIZAR EventualConsistencyValidator!)
        String boundedContext = specificationService.getCurrentSpec().getBoundedContextName();
        String aggregateName = specificationService.getCurrentSpec().getAggregateType();

        // CICLO 14: Buscar aggregateState do step anterior (step que este depende)
        String expectedAggregateState = getPreviousStepAggregateState(step, workflow);

        log.info("⏳ Aguardando consistência eventual: aggregateId={}, expectedAggregateState='{}'",
                aggregateId, expectedAggregateState);

        Map<String, Object> currentAggregateState = consistencyValidator.waitForConsistency(
                aggregateId,
                boundedContext,
                aggregateName,
                workflow.getTenantId(),
                expectedAggregateState
        );

        log.info("✅ Consistência eventual confirmada: virtualId={}, aggregateId={}, expectedAggregateState='{}'",
                virtualId, aggregateId, expectedAggregateState);
        log.info("✅ Estado atual do agregado retornado pelo validator: {}", currentAggregateState);
        log.info("✅ Status no estado retornado: {}", currentAggregateState.get("status"));

        // 3. Construir contexto com estado atual
        GenerationContext context = buildGenerationContext(step, workflow, virtualId, currentAggregateState);

        // 4. Gerar payload via PayloadBuilder (REUTILIZAR!)
        // PayloadBuilder.injectAggregateIdIfNeeded() injetará campo "id" automaticamente
        String payloadJson = payloadBuilder.buildCommandPayload(cmdSpec, step.getCommandName(), context);

        // 5. Parsear JSON → Map
        @SuppressWarnings("unchecked")
        Map<String, Object> payloadMap = objectMapper.readValue(payloadJson, Map.class);
        // Remover envelope do comando se existir
        if (payloadMap.containsKey(step.getCommandName())) {
            payloadMap = (Map<String, Object>) payloadMap.get(step.getCommandName());
        }

        // payloadMap já contém campo "id" injetado por PayloadBuilder
        log.info("📦 Payload gerado para TRANSIÇÃO - campos: {}", payloadMap.keySet());
        log.info("📦 Payload contém campo 'id'? {} - Valor: {}",
                 payloadMap.containsKey("id"), payloadMap.get("id"));
        log.info("📦 Payload contém campo 'status'? {} - Valor: {}",
                 payloadMap.containsKey("status"), payloadMap.get("status"));
        log.info("📦 Payload COMPLETO que será enviado ao Maestro: {}", payloadMap);

        // VALIDAÇÃO CRÍTICA: Garantir que campo "id" está presente e não-vazio
        if (!payloadMap.containsKey("id")) {
            throw new IllegalStateException(
                    String.format("ERRO CRÍTICO: Payload de comando de TRANSIÇÃO não contém campo 'id'. " +
                                 "CommandName=%s, toElement=%s, aggregateId=%s, campos=%s",
                            step.getCommandName(), element.getToElement(), aggregateId, payloadMap.keySet())
            );
        }

        String idInPayload = payloadMap.get("id").toString();
        if (idInPayload == null || idInPayload.isBlank()) {
            throw new IllegalStateException(
                    String.format("ERRO CRÍTICO: Campo 'id' no payload está vazio/null. " +
                                 "CommandName=%s, toElement=%s, aggregateId=%s",
                            step.getCommandName(), element.getToElement(), aggregateId)
            );
        }

        log.info("VALIDAÇÃO OK: Campo 'id' presente e valorado: {}", idInPayload);

        // 6. Construir MaestroRequest
        MaestroRequest maestroRequest = maestroPayloadEnricher.buildMaestroRequest(
                element.getToElement(),
                payloadMap,
                aggregateId  // processInstance = aggregateId para comando de transição
        );

        // 7. Executar via MaestroClient

        // CICLO 10: Setar contexto para rastreamento HTTP
        // CICLO 11: Extrair phaseIndex e phaseName do WorkflowExecution (Timeline Batch)
        String executionId = execution.getExecutionId();
        Integer phaseIndex = execution.getPhaseIndex();
        String phaseName = execution.getPhaseName();

        if (phaseIndex != null) {
            // Contexto com phaseIndex (Timeline Batch)
            ExecutionContext.set(executionId, step.getStepId(), boundedContext, aggregateName,
                                step.getCommandName(), workflow.getTenantId(), element.getToElement(),
                                phaseIndex, phaseName);
        } else {
            // Contexto sem phaseIndex (workflow direto)
            ExecutionContext.set(executionId, step.getStepId(), boundedContext, aggregateName,
                                step.getCommandName(), workflow.getTenantId(), element.getToElement());
        }

        log.info("Enviando comando de TRANSIÇÃO ao Maestro: stepId={}, commandName={}, toElement={}, aggregateId={}, phaseIndex={}, phaseName={}",
                 step.getStepId(), step.getCommandName(), element.getToElement(), aggregateId, phaseIndex, phaseName);

        MaestroResponse maestroResponse;
        try {
            maestroResponse = maestroClient.executeCommand(maestroRequest, workflow.getTenantPid());
        } finally {
            // Limpar contexto (evita memory leak)
            ExecutionContext.clear();
        }

        // 8. Verificar resposta
        String maestroStatus = maestroResponse.getStatus();
        log.info("📥 MAESTRO RESPONDEU:");
        log.info("📥   status (BPMN): {}", maestroStatus);
        log.info("📥   expectedStatus: {}", step.getExpectedStatus());
        log.info("📥   processInstance: {}", maestroResponse.getProcessInstance());
        log.info("📥   statusCode: {}", maestroResponse.getStatusCode());
        log.info("📥   waitingFor: {}", maestroResponse.getWaitingFor());

        if (maestroResponse.getData() != null) {
            log.info("📥   response.data (status no payload retornado): {}", maestroResponse.getData().get("status"));
        }

        if (!isExpectedStatus(maestroStatus, step)) {
            throw new IllegalStateException(
                    String.format("Maestro retornou status inesperado para toElement '%s'. " +
                                 "Esperado: %s, Recebido: %s, Error: %s",
                            element.getToElement(), step.getExpectedStatus(), maestroStatus, maestroResponse.getError())
            );
        }

        // Log diferenciado para status não-COMPLETED
        if (!"COMPLETED".equals(maestroStatus)) {
            log.info("Comando de transição aceito com status não-padrão: status={}, aggregateId={}",
                     maestroStatus, aggregateId);
        }

        log.info("✅ Comando de transição executado com sucesso: aggregateId={}", aggregateId);
        log.info("🔷 ========== FIM STEP {} ==========", step.getStepId());

        // 9. Atualizar ProcessInstance
        ProcessInstance processInstance = processInstanceRepository.findByVirtualId(workflow.getTenantPid(), virtualId);
        if (processInstance != null) {
            processInstance.setCurrentElement(element.getToElement());
            processInstance.setUpdatedAt(Instant.now());
            processInstanceRepository.save(processInstance);
        }

        // 10. Atualizar StepExecution com aggregateId
        stepExecution.setAggregateId(aggregateId);

        return maestroResponse;
    }

    /**
     * Constrói GenerationContext para geração de payload.
     * REUTILIZA lógica do WorkflowExecutor existente.
     */
    private GenerationContext buildGenerationContext(
            WorkflowStep step,
            Workflow workflow,
            Integer virtualId,
            Map<String, Object> currentAggregateState) {

        AggregateSpecification aggSpec = specificationService.getCurrentSpec();
        String aggregateFQN = aggSpec.getFullQualifiedName();
        String boundedContext = aggSpec.getBoundedContextName();
        String aggregateName = aggSpec.getAggregateType();

        return GenerationContext.builder()
                .virtualId(virtualId)
                .commandName(step.getCommandName())
                .tenantId(workflow.getTenantId())
                .aggregateFullyQualifiedName(aggregateFQN)
                .orgName(aggSpec.getOrgName())
                .projectName(aggSpec.getProjectName())
                .boundedContext(boundedContext)
                .aggregateName(aggregateName)
                .currentAggregateState(currentAggregateState)
                .userProvidedData(workflow.getOverrides())  // Overrides globais
                .build();
    }

    /**
     * Resolve virtualIdRefs → virtualIds.
     * REUTILIZA lógica do WorkflowExecutor existente (contador global).
     */
    private Map<String, Integer> resolveVirtualIdRefs(Workflow workflow) {
        Map<String, Integer> virtualIdMap = new HashMap<>();

        for (WorkflowStep step : workflow.getSteps()) {
            String ref = step.getVirtualIdRef();
            if (ref != null && !virtualIdMap.containsKey(ref)) {
                int virtualId = nextVirtualId.getAndIncrement();
                virtualIdMap.put(ref, virtualId);
                log.debug("VirtualIdRef resolvido: {} → {}", ref, virtualId);
            }
        }

        return virtualIdMap;
    }

    /**
     * Verifica se status retornado pelo Maestro é esperado para o step.
     *
     * Compara com lista de status declarados em step.expectedStatus.
     *
     * @param maestroStatus Status retornado pelo Maestro
     * @param step WorkflowStep com expectedStatus
     * @return true se status é esperado, false caso contrário
     */
    private boolean isExpectedStatus(String maestroStatus, WorkflowStep step) {
        java.util.List<String> expectedStatus = step.getExpectedStatus();

        // Default: aceitar apenas COMPLETED
        if (expectedStatus == null || expectedStatus.isEmpty()) {
            expectedStatus = java.util.List.of("COMPLETED");
        }

        return expectedStatus.contains(maestroStatus);
    }

    /**
     * Busca aggregateState do step anterior (step do qual o atual depende).
     *
     * Lógica:
     * 1. Se step atual não tem dependsOn → retorna null (comando de criação)
     * 2. Se tem dependsOn → busca primeiro stepId da lista
     * 3. Localiza step correspondente no workflow
     * 4. Retorna aggregateState do step encontrado
     *
     * IMPORTANTE: Assumimos que dependsOn[0] é o step imediatamente anterior
     * que executou sobre o mesmo agregado (virtualIdRef igual).
     *
     * CICLO 14 - Aguardar transição de estado do agregado
     *
     * @param currentStep Step atual
     * @param workflow Workflow completo
     * @return aggregateState do step anterior (ou null se comando de criação)
     */
    private String getPreviousStepAggregateState(WorkflowStep currentStep, Workflow workflow) {
        // Caso 1: Step sem dependências → comando de criação
        if (currentStep.getDependsOn() == null || currentStep.getDependsOn().isEmpty()) {
            log.debug("Step {} não possui dependsOn - comando de criação (aggregateState=null)",
                    currentStep.getStepId());
            return null;
        }

        // Caso 2: Buscar step anterior (primeiro da lista dependsOn)
        Integer previousStepId = currentStep.getDependsOn().get(0);

        WorkflowStep previousStep = workflow.getSteps().stream()
                .filter(s -> s.getStepId().equals(previousStepId))
                .findFirst()
                .orElse(null);

        if (previousStep == null) {
            log.warn("Step {} depende de step {} mas este não foi encontrado no workflow",
                    currentStep.getStepId(), previousStepId);
            return null;
        }

        String previousAggregateState = previousStep.getAggregateState();
        log.debug("Step {} depende de step {} com aggregateState='{}'",
                currentStep.getStepId(), previousStepId, previousAggregateState);

        return previousAggregateState;
    }
}
