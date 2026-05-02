package com.yc.robot.core.service;

import java.io.StringWriter;
import java.util.List;

import org.springframework.stereotype.Service;

import com.opencsv.CSVWriter;
import com.yc.robot.core.domain.metrics.ConsistencyDelayMetric;
import com.yc.robot.core.domain.metrics.HttpRequestMetric;
import com.yc.robot.core.domain.metrics.StepExecutionMetric;
import com.yc.robot.core.domain.metrics.WorkflowAggregateMetric;
import com.yc.robot.core.domain.metrics.WorkflowExecutionMetric;
import com.yc.robot.core.repository.ConsistencyDelayMetricRepository;
import com.yc.robot.core.repository.HttpRequestMetricRepository;
import com.yc.robot.core.repository.StepExecutionMetricRepository;
import com.yc.robot.core.repository.WorkflowAggregateMetricRepository;
import com.yc.robot.core.repository.WorkflowExecutionMetricRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Service para exportação de métricas em formato CSV.
 *
 * Gera CSVs compatíveis com Python/Pandas para análise de dados e geração de gráficos.
 *
 * CICLO 5: Métricas e Observabilidade
 * CICLO 10: HTTP Request Metrics
 * CICLO 13: Consistency Delay Metrics
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CsvExportService {

	private final WorkflowExecutionMetricRepository workflowMetricRepo;
	private final StepExecutionMetricRepository stepMetricRepo;
	private final WorkflowAggregateMetricRepository aggregateMetricRepo;
	private final HttpRequestMetricRepository httpRequestMetricRepo;
	private final ConsistencyDelayMetricRepository consistencyDelayMetricRepo;

	/**
	 * Exporta todas as execuções de workflows para CSV.
	 *
	 * @return CSV como String
	 */
	public String exportWorkflowExecutions() {
		log.info("Exportando workflow executions para CSV...");

		try {
			List<WorkflowExecutionMetric> metrics = workflowMetricRepo.findAll();

			StringWriter writer = new StringWriter();
			CSVWriter csvWriter = new CSVWriter(writer);

			// Header
			String[] header = {
					"executionId", "workflowName", "status", "startTime", "endTime", "durationMs",
					"totalSteps", "completedSteps", "failedSteps", "successRate", "aggregateCount",
					"tenantId", "description", "errorMessage", "createdAt"
			};
			csvWriter.writeNext(header);

			// Data
			for (WorkflowExecutionMetric metric : metrics) {
				String[] row = {
						metric.getExecutionId(),
						metric.getWorkflowName(),
						metric.getStatus(),
						metric.getStartTime() != null ? metric.getStartTime().toString() : "",
						metric.getEndTime() != null ? metric.getEndTime().toString() : "",
						metric.getDurationMs() != null ? metric.getDurationMs().toString() : "",
						metric.getTotalSteps().toString(),
						metric.getCompletedSteps().toString(),
						metric.getFailedSteps().toString(),
						String.format("%.2f", metric.getSuccessRate()),
						metric.getAggregateCount() != null ? metric.getAggregateCount().toString() : "1",
						metric.getTenantId(),
						metric.getDescription() != null ? metric.getDescription() : "",
						metric.getErrorMessage() != null ? metric.getErrorMessage() : "",
						metric.getCreatedAt().toString()
				};
				csvWriter.writeNext(row);
			}

			csvWriter.close();

			log.info("Exportação de workflow executions concluída: {} registros", metrics.size());
			return writer.toString();

		} catch (Exception e) {
			log.error("Erro ao exportar workflow executions: {}", e.getMessage(), e);
			throw new RuntimeException("Falha na exportação de workflow executions", e);
		}
	}

	/**
	 * Exporta todos os steps para CSV.
	 *
	 * @return CSV como String
	 */
	public String exportStepExecutions() {
		log.info("Exportando step executions para CSV...");

		try {
			List<StepExecutionMetric> metrics = stepMetricRepo.findAll();

			StringWriter writer = new StringWriter();
			CSVWriter csvWriter = new CSVWriter(writer);

			// Header
			String[] header = {
					"id", "executionId", "stepId", "commandName", "virtualId", "aggregateId",
					"status", "startTime", "endTime", "durationMs", "aggregateIndex",
					"virtualIdRef", "errorMessage", "createdAt"
			};
			csvWriter.writeNext(header);

			// Data
			for (StepExecutionMetric metric : metrics) {
				String[] row = {
						metric.getId().toString(),
						metric.getExecutionId(),
						metric.getStepId().toString(),
						metric.getCommandName(),
						metric.getVirtualId().toString(),
						metric.getAggregateId() != null ? metric.getAggregateId() : "",
						metric.getStatus(),
						metric.getStartTime() != null ? metric.getStartTime().toString() : "",
						metric.getEndTime() != null ? metric.getEndTime().toString() : "",
						metric.getDurationMs() != null ? metric.getDurationMs().toString() : "",
						metric.getAggregateIndex() != null ? metric.getAggregateIndex().toString() : "",
						metric.getVirtualIdRef() != null ? metric.getVirtualIdRef() : "",
						metric.getErrorMessage() != null ? metric.getErrorMessage() : "",
						metric.getCreatedAt().toString()
				};
				csvWriter.writeNext(row);
			}

			csvWriter.close();

			log.info("Exportação de step executions concluída: {} registros", metrics.size());
			return writer.toString();

		} catch (Exception e) {
			log.error("Erro ao exportar step executions: {}", e.getMessage(), e);
			throw new RuntimeException("Falha na exportação de step executions", e);
		}
	}

	/**
	 * Exporta métricas agregadas para CSV.
	 *
	 * @return CSV como String
	 */
	public String exportAggregateMetrics() {
		log.info("Exportando aggregate metrics para CSV...");

		try {
			List<WorkflowAggregateMetric> metrics = aggregateMetricRepo.findAll();

			StringWriter writer = new StringWriter();
			CSVWriter csvWriter = new CSVWriter(writer);

			// Header
			String[] header = {
					"workflowName", "totalExecutions", "successCount", "failedCount", "partialCount",
					"successRate", "avgDurationMs", "minDurationMs", "maxDurationMs",
					"lastExecutionTime", "firstExecutionTime", "updatedAt"
			};
			csvWriter.writeNext(header);

			// Data
			for (WorkflowAggregateMetric metric : metrics) {
				String[] row = {
						metric.getWorkflowName(),
						metric.getTotalExecutions().toString(),
						metric.getSuccessCount().toString(),
						metric.getFailedCount().toString(),
						metric.getPartialCount().toString(),
						String.format("%.2f", metric.getSuccessRate()),
						metric.getAvgDurationMs().toString(),
						metric.getMinDurationMs().toString(),
						metric.getMaxDurationMs().toString(),
						metric.getLastExecutionTime() != null ? metric.getLastExecutionTime().toString() : "",
						metric.getFirstExecutionTime() != null ? metric.getFirstExecutionTime().toString() : "",
						metric.getUpdatedAt().toString()
				};
				csvWriter.writeNext(row);
			}

			csvWriter.close();

			log.info("Exportação de aggregate metrics concluída: {} registros", metrics.size());
			return writer.toString();

		} catch (Exception e) {
			log.error("Erro ao exportar aggregate metrics: {}", e.getMessage(), e);
			throw new RuntimeException("Falha na exportação de aggregate metrics", e);
		}
	}

	/**
	 * Exporta todas as requisições HTTP para CSV.
	 *
	 * CICLO 10: Métricas HTTP Detalhadas
	 *
	 * @return CSV como String
	 */
	public String exportHttpRequests() {
		log.info("Exportando HTTP requests para CSV...");

		try {
			List<HttpRequestMetric> metrics = httpRequestMetricRepo.findAll();

			StringWriter writer = new StringWriter();
			CSVWriter csvWriter = new CSVWriter(writer);

			// Header
			String[] header = {
					"id", "execution_id", "step_id", "phase_index", "phase_name",
					"service_type", "http_method", "request_url",
					"to_element", "bounded_context", "aggregate_name", "command_name",
					"request_time", "response_time", "duration_ms",
					"request_size_bytes", "response_size_bytes",
					"http_status_code", "result_type", "error_message", "tenant_id", "created_at"
			};
			csvWriter.writeNext(header);

			// Data
			for (HttpRequestMetric metric : metrics) {
				String[] row = {
						metric.getId() != null ? metric.getId().toString() : "",
						metric.getExecutionId() != null ? metric.getExecutionId() : "",
						metric.getStepId() != null ? metric.getStepId().toString() : "",
						metric.getPhaseIndex() != null ? metric.getPhaseIndex().toString() : "",
						metric.getPhaseName() != null ? metric.getPhaseName() : "",
						metric.getServiceType() != null ? metric.getServiceType() : "",
						metric.getHttpMethod() != null ? metric.getHttpMethod() : "",
						metric.getRequestUrl() != null ? metric.getRequestUrl() : "",
						metric.getToElement() != null ? metric.getToElement() : "",
						metric.getBoundedContext() != null ? metric.getBoundedContext() : "",
						metric.getAggregateName() != null ? metric.getAggregateName() : "",
						metric.getCommandName() != null ? metric.getCommandName() : "",
						metric.getRequestTime() != null ? metric.getRequestTime().toString() : "",
						metric.getResponseTime() != null ? metric.getResponseTime().toString() : "",
						metric.getDurationMs() != null ? metric.getDurationMs().toString() : "",
						metric.getRequestSizeBytes() != null ? metric.getRequestSizeBytes().toString() : "",
						metric.getResponseSizeBytes() != null ? metric.getResponseSizeBytes().toString() : "",
						metric.getHttpStatusCode() != null ? metric.getHttpStatusCode().toString() : "",
						metric.getResultType() != null ? metric.getResultType() : "",
						metric.getErrorMessage() != null ? metric.getErrorMessage() : "",
						metric.getTenantId() != null ? metric.getTenantId() : "",
						metric.getCreatedAt() != null ? metric.getCreatedAt().toString() : ""
				};
				csvWriter.writeNext(row);
			}

			csvWriter.close();

			log.info("Exportação de HTTP requests concluída: {} registros", metrics.size());
			return writer.toString();

		} catch (Exception e) {
			log.error("Erro ao exportar HTTP requests: {}", e.getMessage(), e);
			throw new RuntimeException("Falha na exportação de HTTP requests", e);
		}
	}

	/**
	 * Exporta requisições HTTP filtradas para CSV.
	 *
	 * Este método aceita uma lista pré-filtrada de métricas HTTP, permitindo
	 * exportar apenas as requisições de uma timeline específica ou intervalo de tempo.
	 *
	 * CICLO 10: Métricas HTTP Detalhadas
	 * CORREÇÃO: Isolamento de dados por timeline
	 *
	 * @param metrics Lista de métricas HTTP já filtradas
	 * @return CSV como String
	 */
	public String exportHttpRequests(List<HttpRequestMetric> metrics) {
		log.info("Exportando {} HTTP requests filtradas para CSV...", metrics.size());

		try {
			StringWriter writer = new StringWriter();
			CSVWriter csvWriter = new CSVWriter(writer);

			// Header
			String[] header = {
					"id", "execution_id", "step_id", "phase_index", "phase_name",
					"service_type", "http_method", "request_url",
					"to_element", "bounded_context", "aggregate_name", "command_name",
					"request_time", "response_time", "duration_ms",
					"request_size_bytes", "response_size_bytes",
					"http_status_code", "result_type", "error_message", "tenant_id", "created_at"
			};
			csvWriter.writeNext(header);

			// Data
			for (HttpRequestMetric metric : metrics) {
				String[] row = {
						metric.getId() != null ? metric.getId().toString() : "",
						metric.getExecutionId() != null ? metric.getExecutionId() : "",
						metric.getStepId() != null ? metric.getStepId().toString() : "",
						metric.getPhaseIndex() != null ? metric.getPhaseIndex().toString() : "",
						metric.getPhaseName() != null ? metric.getPhaseName() : "",
						metric.getServiceType() != null ? metric.getServiceType() : "",
						metric.getHttpMethod() != null ? metric.getHttpMethod() : "",
						metric.getRequestUrl() != null ? metric.getRequestUrl() : "",
						metric.getToElement() != null ? metric.getToElement() : "",
						metric.getBoundedContext() != null ? metric.getBoundedContext() : "",
						metric.getAggregateName() != null ? metric.getAggregateName() : "",
						metric.getCommandName() != null ? metric.getCommandName() : "",
						metric.getRequestTime() != null ? metric.getRequestTime().toString() : "",
						metric.getResponseTime() != null ? metric.getResponseTime().toString() : "",
						metric.getDurationMs() != null ? metric.getDurationMs().toString() : "",
						metric.getRequestSizeBytes() != null ? metric.getRequestSizeBytes().toString() : "",
						metric.getResponseSizeBytes() != null ? metric.getResponseSizeBytes().toString() : "",
						metric.getHttpStatusCode() != null ? metric.getHttpStatusCode().toString() : "",
						metric.getResultType() != null ? metric.getResultType() : "",
						metric.getErrorMessage() != null ? metric.getErrorMessage() : "",
						metric.getTenantId() != null ? metric.getTenantId() : "",
						metric.getCreatedAt() != null ? metric.getCreatedAt().toString() : ""
				};
				csvWriter.writeNext(row);
			}

			csvWriter.close();

			log.info("Exportação de HTTP requests filtradas concluída: {} registros", metrics.size());
			return writer.toString();

		} catch (Exception e) {
			log.error("Erro ao exportar HTTP requests filtradas: {}", e.getMessage(), e);
			throw new RuntimeException("Falha na exportação de HTTP requests filtradas", e);
		}
	}

	/**
	 * Exporta todas as métricas de consistency delay para CSV.
	 *
	 * CICLO 13: Adaptive Consistency Delay
	 *
	 * @return CSV como String
	 */
	public String exportConsistencyDelays() {
		log.info("Exportando consistency delay metrics para CSV...");

		try {
			List<ConsistencyDelayMetric> metrics = consistencyDelayMetricRepo.findAll();

			StringWriter writer = new StringWriter();
			CSVWriter csvWriter = new CSVWriter(writer);

			// Header
			String[] header = {
					"id", "aggregate_id", "bounded_context", "aggregate_name",
					"execution_id", "step_id", "phase_index", "phase_name",
					"command_executed_at", "consistency_achieved_at", "propagation_delay_ms",
					"retries_used", "initial_delay_ms", "tenant_id", "created_at"
			};
			csvWriter.writeNext(header);

			// Data
			for (ConsistencyDelayMetric metric : metrics) {
				String[] row = {
						metric.getId() != null ? metric.getId().toString() : "",
						metric.getAggregateId() != null ? metric.getAggregateId() : "",
						metric.getBoundedContext() != null ? metric.getBoundedContext() : "",
						metric.getAggregateName() != null ? metric.getAggregateName() : "",
						metric.getExecutionId() != null ? metric.getExecutionId() : "",
						metric.getStepId() != null ? metric.getStepId().toString() : "",
						metric.getPhaseIndex() != null ? metric.getPhaseIndex().toString() : "",
						metric.getPhaseName() != null ? metric.getPhaseName() : "",
						metric.getCommandExecutedAt() != null ? metric.getCommandExecutedAt().toString() : "",
						metric.getConsistencyAchievedAt() != null ? metric.getConsistencyAchievedAt().toString() : "",
						metric.getPropagationDelayMs() != null ? metric.getPropagationDelayMs().toString() : "",
						metric.getRetriesUsed() != null ? metric.getRetriesUsed().toString() : "",
						metric.getInitialDelayMs() != null ? metric.getInitialDelayMs().toString() : "",
						metric.getTenantId() != null ? metric.getTenantId() : "",
						metric.getCreatedAt() != null ? metric.getCreatedAt().toString() : ""
				};
				csvWriter.writeNext(row);
			}

			csvWriter.close();

			log.info("Exportação de consistency delay metrics concluída: {} registros", metrics.size());
			return writer.toString();

		} catch (Exception e) {
			log.error("Erro ao exportar consistency delay metrics: {}", e.getMessage(), e);
			throw new RuntimeException("Falha na exportação de consistency delay metrics", e);
		}
	}
}
