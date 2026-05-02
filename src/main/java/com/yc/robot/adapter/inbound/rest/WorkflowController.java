package com.yc.robot.adapter.inbound.rest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.core.domain.workflow.Workflow;
import com.yc.robot.core.domain.workflow.WorkflowExecution;
import com.yc.robot.core.domain.workflow.WorkflowStatus;
import com.yc.robot.core.repository.WorkflowExecutionRepository;
import com.yc.robot.core.service.WorkflowExecutor;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * REST Controller para execução e gerenciamento de workflows.
 *
 * Endpoints:
 * - POST /workflows/execute: Registra e executa workflow
 * - GET /workflows/{executionId}: Consulta execução por ID
 * - GET /workflows/executions: Lista todas execuções
 *
 * CICLO 1: Apenas registra workflow (status=PENDING)
 * CICLO 2: Implementa execução síncrona
 * CICLO 3: Implementa execução assíncrona + endpoints de status
 */
@Slf4j
@RestController
@RequestMapping("/workflows")
@RequiredArgsConstructor
public class WorkflowController {

	private final WorkflowExecutionRepository workflowExecutionRepository;
	private final WorkflowExecutor workflowExecutor;

	/**
	 * Registra e executa um workflow.
	 *
	 * CICLO 1: Apenas registrava (status=PENDING)
	 * CICLO 2 (atual): Executa síncronamente (mode=sync)
	 * CICLO 3: Executa assíncronamente (mode=async)
	 *
	 * Query params:
	 * - mode=sync (default): Executa bloqueante e retorna resultado completo
	 * - mode=async: Retorna executionId imediatamente e executa em background
	 *
	 * @param workflow Definição do workflow (JSON)
	 * @param mode Modo de execução (sync ou async)
	 * @return ResponseEntity com resultado
	 */
	@PostMapping("/execute")
	public ResponseEntity<Map<String, Object>> executeWorkflow(
			@RequestBody Workflow workflow,
			@org.springframework.web.bind.annotation.RequestParam(defaultValue = "sync") String mode) {

		log.info("POST /workflows/execute?mode={}: workflowName={}", mode, workflow.getWorkflowName());

		try {
			// Validar workflow básico
			validateWorkflow(workflow);

			// Criar WorkflowExecution (status=PENDING)
			WorkflowExecution execution = WorkflowExecution.builder()
				.workflow(workflow)
				.status(WorkflowStatus.PENDING)
				.build();

			// Salvar no repository (gera executionId)
			execution = workflowExecutionRepository.save(execution);

			log.info("Workflow registrado: executionId={}, workflowName={}",
				execution.getExecutionId(), workflow.getWorkflowName());

			// Executar baseado no modo
			if ("sync".equalsIgnoreCase(mode)) {
				// CICLO 2: Execução síncrona
				log.info("Modo síncrono: executando workflow bloqueante...");
				execution = workflowExecutor.executeSynchronous(execution);

				// Resposta com WorkflowExecution completo
				Map<String, Object> response = buildExecutionResponse(execution);
				return ResponseEntity.ok(response);

			} else if ("async".equalsIgnoreCase(mode)) {
				// CICLO 3: Execução assíncrona
				log.info("Modo assíncrono: submetendo workflow para execução em background...");
				execution = workflowExecutor.executeAsynchronous(execution);

				// Resposta com executionId e status=PENDING (execução em background)
				Map<String, Object> response = new LinkedHashMap<>();
				response.put("executionId", execution.getExecutionId());
				response.put("workflowName", execution.getWorkflow().getWorkflowName());
				response.put("status", execution.getStatus());
				response.put("message", "Workflow submetido para execução assíncrona. Use GET /workflows/" +
					execution.getExecutionId() + " para consultar status.");

				return ResponseEntity.accepted().body(response); // HTTP 202 Accepted

			} else {
				// Modo inválido
				Map<String, Object> error = new LinkedHashMap<>();
				error.put("status", "ERROR");
				error.put("message", "Modo inválido: " + mode + ". Use 'sync' ou 'async'");
				return ResponseEntity.badRequest().body(error);
			}

		} catch (IllegalArgumentException e) {
			log.error("Validação de workflow falhou: {}", e.getMessage());

			Map<String, Object> error = new LinkedHashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Validação de workflow falhou: " + e.getMessage());

			return ResponseEntity.badRequest().body(error);

		} catch (Exception e) {
			log.error("Erro ao registrar workflow: {}", e.getMessage(), e);

			Map<String, Object> error = new LinkedHashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao registrar workflow: " + e.getMessage());

			return ResponseEntity.internalServerError().body(error);
		}
	}

	/**
	 * Consulta execução de workflow por ID.
	 *
	 * @param executionId ID da execução
	 * @return ResponseEntity com WorkflowExecution completo
	 */
	@GetMapping("/{executionId}")
	public ResponseEntity<Map<String, Object>> getWorkflowExecution(@PathVariable String executionId) {
		log.info("GET /workflows/{}", executionId);

		try {
			Optional<WorkflowExecution> execution = workflowExecutionRepository.findById(executionId);

			if (execution.isEmpty()) {
				Map<String, Object> error = new LinkedHashMap<>();
				error.put("status", "ERROR");
				error.put("message", "Execução não encontrada: " + executionId);

				return ResponseEntity.notFound().build();
			}

			// Converter para Map (para JSON serialização)
			Map<String, Object> response = new LinkedHashMap<>();
			response.put("executionId", execution.get().getExecutionId());
			response.put("status", execution.get().getStatus());
			response.put("workflowName", execution.get().getWorkflow().getWorkflowName());
			response.put("startTime", execution.get().getStartTime());
			response.put("endTime", execution.get().getEndTime());
			response.put("durationMs", execution.get().getDurationMs());
			response.put("progress", execution.get().getProgress());
			response.put("stepExecutions", execution.get().getStepExecutions());
			response.put("subExecutions", execution.get().getSubExecutions());
			response.put("errorMessage", execution.get().getErrorMessage());

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar workflow execution: {}", e.getMessage(), e);

			Map<String, Object> error = new LinkedHashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao consultar workflow execution: " + e.getMessage());

			return ResponseEntity.internalServerError().body(error);
		}
	}

	/**
	 * Lista todas execuções de workflows.
	 *
	 * @return ResponseEntity com lista de execuções (resumo)
	 */
	@GetMapping("/executions")
	public ResponseEntity<Map<String, Object>> listWorkflowExecutions() {
		log.info("GET /workflows/executions");

		try {
			List<WorkflowExecution> executions = workflowExecutionRepository.findAll();

			// Converter para resumo (não retornar workflow completo)
			List<Map<String, Object>> summary = executions.stream()
				.map(exec -> {
					Map<String, Object> item = new LinkedHashMap<>();
					item.put("executionId", exec.getExecutionId());
					item.put("workflowName", exec.getWorkflow().getWorkflowName());
					item.put("status", exec.getStatus());
					item.put("startTime", exec.getStartTime());
					item.put("endTime", exec.getEndTime());
					item.put("durationMs", exec.getDurationMs());
					item.put("progress", exec.getProgress());
					return item;
				})
				.toList();

			Map<String, Object> response = new LinkedHashMap<>();
			response.put("total", executions.size());
			response.put("executions", summary);

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao listar workflow executions: {}", e.getMessage(), e);

			Map<String, Object> error = new LinkedHashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao listar workflow executions: " + e.getMessage());

			return ResponseEntity.internalServerError().body(error);
		}
	}

	/**
	 * Valida workflow básico (campos obrigatórios).
	 *
	 * @param workflow Workflow a validar
	 * @throws IllegalArgumentException se validação falhar
	 */
	private void validateWorkflow(Workflow workflow) {
		if (workflow == null) {
			throw new IllegalArgumentException("Workflow não pode ser null");
		}

		if (workflow.getWorkflowName() == null || workflow.getWorkflowName().isBlank()) {
			throw new IllegalArgumentException("workflowName é obrigatório");
		}

		if (workflow.getTenantId() == null || workflow.getTenantId().isBlank()) {
			throw new IllegalArgumentException("tenantId é obrigatório");
		}

		if (workflow.getSteps() == null || workflow.getSteps().isEmpty()) {
			throw new IllegalArgumentException("steps não pode ser vazio");
		}

		// Validar cada step
		for (int i = 0; i < workflow.getSteps().size(); i++) {
			var step = workflow.getSteps().get(i);

			if (step.getStepId() == null) {
				throw new IllegalArgumentException("Step " + i + ": stepId é obrigatório");
			}

			// Determinar stepType (default: "cqrs-command")
			String stepType = step.getStepType() != null ? step.getStepType() : "cqrs-command";

			// Validação condicional baseada em stepType
			if ("entity-create".equals(stepType)) {
				// Step de criação de entidade
				if (step.getEntityName() == null || step.getEntityName().isBlank()) {
					throw new IllegalArgumentException("Step " + i + ": entityName é obrigatório quando stepType='entity-create'");
				}
				// virtualIdRef NÃO é obrigatório para entity-create
			} else {
				// Step de comando CQRS (comportamento original)
				if (step.getCommandName() == null || step.getCommandName().isBlank()) {
					throw new IllegalArgumentException("Step " + i + ": commandName é obrigatório quando stepType='cqrs-command'");
				}

				if (step.getVirtualIdRef() == null || step.getVirtualIdRef().isBlank()) {
					throw new IllegalArgumentException("Step " + i + ": virtualIdRef é obrigatório quando stepType='cqrs-command'");
				}
			}

			// CICLO 8: Validar expectedStatus (se fornecido)
			if (step.getExpectedStatus() != null && !step.getExpectedStatus().isEmpty()) {
				for (String status : step.getExpectedStatus()) {
					if (!isValidMaestroStatus(status)) {
						throw new IllegalArgumentException(
							String.format("Step %d (commandName=%s): expectedStatus inválido '%s'. " +
										 "Valores aceitos: COMPLETED, WAITING_EVENT, PENDING_DATA_ID",
									step.getStepId(), step.getCommandName(), status)
						);
					}
				}
			}
		}

		log.debug("Workflow validado com sucesso: {} steps", workflow.getSteps().size());
	}

	/**
	 * Verifica se status do Maestro é válido.
	 *
	 * Valores aceitos:
	 * - COMPLETED: Comando processado completamente
	 * - WAITING_EVENT: Comando aceito, aguardando evento (BPMN intermediate catch events)
	 * - PENDING_DATA_ID: Criação assíncrona
	 *
	 * CICLO 8 - Maestro Integration
	 *
	 * @param status Status a validar
	 * @return true se válido, false caso contrário
	 */
	private boolean isValidMaestroStatus(String status) {
		return status != null &&
			   (status.equals("COMPLETED") ||
			    status.equals("WAITING_EVENT") ||
			    status.equals("PENDING_DATA_ID"));
	}

	/**
	 * Constrói resposta Map a partir de WorkflowExecution (para JSON serialização).
	 *
	 * @param execution WorkflowExecution
	 * @return Map com dados da execução
	 */
	private Map<String, Object> buildExecutionResponse(WorkflowExecution execution) {
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("executionId", execution.getExecutionId());
		response.put("workflowName", execution.getWorkflow().getWorkflowName());
		response.put("status", execution.getStatus());
		response.put("startTime", execution.getStartTime());
		response.put("endTime", execution.getEndTime());
		response.put("durationMs", execution.getDurationMs());
		response.put("progress", execution.getProgress());
		response.put("stepExecutions", execution.getStepExecutions());
		response.put("subExecutions", execution.getSubExecutions());
		response.put("errorMessage", execution.getErrorMessage());
		return response;
	}
}
