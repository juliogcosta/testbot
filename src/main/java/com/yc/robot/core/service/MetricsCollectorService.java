package com.yc.robot.core.service;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yc.robot.core.domain.metrics.StepExecutionMetric;
import com.yc.robot.core.domain.metrics.WorkflowAggregateMetric;
import com.yc.robot.core.domain.metrics.WorkflowExecutionMetric;
import com.yc.robot.core.domain.workflow.AggregateExecution;
import com.yc.robot.core.domain.workflow.StepExecution;
import com.yc.robot.core.domain.workflow.WorkflowExecution;
import com.yc.robot.core.repository.StepExecutionMetricRepository;
import com.yc.robot.core.repository.WorkflowAggregateMetricRepository;
import com.yc.robot.core.repository.WorkflowExecutionMetricRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Service para coleta e persistência de métricas de workflows.
 *
 * Responsabilidades:
 * - Persistir métricas de execuções de workflows no H2
 * - Persistir métricas de steps individuais
 * - Calcular e atualizar métricas agregadas
 * - Prover dados para exportação CSV e dashboards
 *
 * CICLO 5: Métricas e Observabilidade
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MetricsCollectorService {

	private final WorkflowExecutionMetricRepository workflowMetricRepo;
	private final StepExecutionMetricRepository stepMetricRepo;
	private final WorkflowAggregateMetricRepository aggregateMetricRepo;

	/**
	 * Registra métricas de uma execução de workflow completa.
	 *
	 * @param execution WorkflowExecution completo
	 */
	@Transactional
	public void recordWorkflowExecution(WorkflowExecution execution) {
		log.info("Registrando métricas de workflow: executionId={}, workflowName={}",
				execution.getExecutionId(), execution.getWorkflow().getWorkflowName());

		try {
			// 1. Persistir métricas do workflow
			WorkflowExecutionMetric workflowMetric = buildWorkflowMetric(execution);
			workflowMetricRepo.save(workflowMetric);

			// 2. Persistir métricas dos steps
			recordStepExecutions(execution);

			// 3. Atualizar métricas agregadas
			updateAggregateMetrics(execution.getWorkflow().getWorkflowName());

			log.info("Métricas registradas com sucesso: executionId={}", execution.getExecutionId());

		} catch (Exception e) {
			log.error("Erro ao registrar métricas do workflow {}: {}", execution.getExecutionId(), e.getMessage(), e);
			// Não propaga exceção - coleta de métricas não deve quebrar fluxo principal
		}
	}

	/**
	 * Registra métricas de steps individuais.
	 */
	private void recordStepExecutions(WorkflowExecution execution) {
		// Steps diretos (aggregateCount=1)
		if (execution.getStepExecutions() != null) {
			for (StepExecution step : execution.getStepExecutions()) {
				StepExecutionMetric stepMetric = buildStepMetric(step, execution.getExecutionId(), null);
				stepMetricRepo.save(stepMetric);
			}
		}

		// Steps de sub-execuções (aggregateCount > 1)
		if (execution.getSubExecutions() != null) {
			for (AggregateExecution subExec : execution.getSubExecutions()) {
				for (StepExecution step : subExec.getStepExecutions()) {
					StepExecutionMetric stepMetric = buildStepMetric(step, execution.getExecutionId(),
							subExec.getAggregateIndex());
					stepMetricRepo.save(stepMetric);
				}
			}
		}
	}

	/**
	 * Atualiza métricas agregadas de um workflow.
	 */
	@Transactional
	public void updateAggregateMetrics(String workflowName) {
		log.debug("Atualizando métricas agregadas: workflowName={}", workflowName);

		try {
			// Buscar todas as execuções desse workflow
			var executions = workflowMetricRepo.findByWorkflowNameOrderByCreatedAtDesc(workflowName);

			if (executions.isEmpty()) {
				log.warn("Nenhuma execução encontrada para workflow: {}", workflowName);
				return;
			}

			// Calcular estatísticas
			long total = executions.size();
			long success = executions.stream().filter(e -> "COMPLETED".equals(e.getStatus())).count();
			long failed = executions.stream().filter(e -> "FAILED".equals(e.getStatus())).count();
			long partial = executions.stream().filter(e -> "PARTIAL".equals(e.getStatus())).count();

			double successRate = (success * 100.0) / total;

			long avgDuration = (long) executions.stream()
					.filter(e -> e.getDurationMs() != null)
					.mapToLong(WorkflowExecutionMetric::getDurationMs)
					.average()
					.orElse(0);

			long minDuration = executions.stream()
					.filter(e -> e.getDurationMs() != null)
					.mapToLong(WorkflowExecutionMetric::getDurationMs)
					.min()
					.orElse(0);

			long maxDuration = executions.stream()
					.filter(e -> e.getDurationMs() != null)
					.mapToLong(WorkflowExecutionMetric::getDurationMs)
					.max()
					.orElse(0);

			Instant lastExecution = executions.get(0).getCreatedAt();
			Instant firstExecution = executions.get(executions.size() - 1).getCreatedAt();

			// Criar ou atualizar métrica agregada
			WorkflowAggregateMetric aggregateMetric = WorkflowAggregateMetric.builder()
					.workflowName(workflowName)
					.totalExecutions(total)
					.successCount(success)
					.failedCount(failed)
					.partialCount(partial)
					.successRate(successRate)
					.avgDurationMs(avgDuration)
					.minDurationMs(minDuration)
					.maxDurationMs(maxDuration)
					.lastExecutionTime(lastExecution)
					.firstExecutionTime(firstExecution)
					.updatedAt(Instant.now())
					.build();

			aggregateMetricRepo.save(aggregateMetric);

			log.debug("Métricas agregadas atualizadas: workflowName={}, total={}, successRate={}%",
					workflowName, total, String.format("%.2f", successRate));

		} catch (Exception e) {
			log.error("Erro ao atualizar métricas agregadas do workflow {}: {}", workflowName, e.getMessage(), e);
		}
	}

	/**
	 * Constrói WorkflowExecutionMetric a partir de WorkflowExecution.
	 */
	private WorkflowExecutionMetric buildWorkflowMetric(WorkflowExecution execution) {
		int totalSteps = execution.getWorkflow().getSteps().size();
		int completedSteps = 0;
		int failedSteps = 0;

		// Contar steps completados/falhados
		if (execution.getStepExecutions() != null) {
			completedSteps += (int) execution.getStepExecutions().stream()
					.filter(s -> "SUCCESS".equals(s.getStatus().toString()))
					.count();
			failedSteps += (int) execution.getStepExecutions().stream()
					.filter(s -> "FAILED".equals(s.getStatus().toString()))
					.count();
		}

		// Se tem sub-execuções, somar
		if (execution.getSubExecutions() != null) {
			for (AggregateExecution subExec : execution.getSubExecutions()) {
				completedSteps += (int) subExec.getStepExecutions().stream()
						.filter(s -> "SUCCESS".equals(s.getStatus().toString()))
						.count();
				failedSteps += (int) subExec.getStepExecutions().stream()
						.filter(s -> "FAILED".equals(s.getStatus().toString()))
						.count();
			}
		}

		double successRate = totalSteps > 0 ? (completedSteps * 100.0) / (completedSteps + failedSteps) : 0.0;

		Integer aggregateCount = Optional.ofNullable(execution.getWorkflow().getConfig())
				.map(c -> c.getAggregateCount())
				.orElse(1);

		// Se aggregateCount ainda for null, usar 1 como default
		if (aggregateCount == null) {
			aggregateCount = 1;
		}

		return WorkflowExecutionMetric.builder()
				.executionId(execution.getExecutionId())
				.workflowName(execution.getWorkflow().getWorkflowName())
				.status(execution.getStatus().toString())
				.startTime(execution.getStartTime())
				.endTime(execution.getEndTime())
				.durationMs(execution.getDurationMs())
				.totalSteps(totalSteps)
				.completedSteps(completedSteps)
				.failedSteps(failedSteps)
				.successRate(successRate)
				.aggregateCount(aggregateCount)
				.tenantId(execution.getWorkflow().getTenantId())
				.description(execution.getWorkflow().getDescription())
				.createdAt(Instant.now())
				.errorMessage(execution.getErrorMessage())
				.build();
	}

	/**
	 * Constrói StepExecutionMetric a partir de StepExecution.
	 */
	private StepExecutionMetric buildStepMetric(StepExecution step, String executionId, Integer aggregateIndex) {
		return StepExecutionMetric.builder()
				.executionId(executionId)
				.stepId(step.getStepId())
				.commandName(step.getCommandName())
				.virtualId(step.getVirtualId())
				.aggregateId(step.getAggregateId())
				.status(step.getStatus().toString())
				.startTime(step.getStartTime())
				.endTime(step.getEndTime())
				.durationMs(step.getDurationMs())
				.aggregateIndex(aggregateIndex)
				.virtualIdRef(step.getVirtualIdRef())
				.errorMessage(step.getErrorMessage())
				.createdAt(Instant.now())
				.build();
	}
}
