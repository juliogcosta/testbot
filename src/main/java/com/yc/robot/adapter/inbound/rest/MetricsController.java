package com.yc.robot.adapter.inbound.rest;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import com.yc.robot.core.domain.metrics.ConsistencyDelayMetric;
import com.yc.robot.core.domain.metrics.WorkflowAggregateMetric;
import com.yc.robot.core.domain.metrics.WorkflowExecutionMetric;
import com.yc.robot.core.repository.ConsistencyDelayMetricRepository;
import com.yc.robot.core.repository.WorkflowAggregateMetricRepository;
import com.yc.robot.core.repository.WorkflowExecutionMetricRepository;
import com.yc.robot.core.service.AdaptiveDelayCalculator;
import com.yc.robot.core.service.CsvExportService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para métricas e exportação de dados.
 *
 * Endpoints:
 * - GET /metrics/export/workflows - Exporta execuções de workflows para CSV
 * - GET /metrics/export/steps - Exporta steps para CSV
 * - GET /metrics/export/aggregates - Exporta métricas agregadas para CSV
 * - GET /metrics/export/http-requests - Exporta requisições HTTP para CSV (CICLO 10)
 * - GET /metrics/export/consistency-delays - Exporta métricas de consistency delay para CSV (CICLO 13)
 * - GET /metrics/workflows/{workflowName} - Consulta métricas de um workflow
 * - GET /metrics/consistency/delays - Consulta estatísticas de consistency delay (CICLO 13)
 * - GET /metrics/dashboard - Dashboard consolidado de métricas
 *
 * CICLO 5: Métricas e Observabilidade
 * CICLO 10: Métricas HTTP Detalhadas
 * CICLO 13: Adaptive Consistency Delay
 */
@Slf4j
@RestController
@RequestMapping("/metrics")
@RequiredArgsConstructor
public class MetricsController {

	private final CsvExportService csvExportService;
	private final WorkflowExecutionMetricRepository workflowMetricRepo;
	private final WorkflowAggregateMetricRepository aggregateMetricRepo;
	private final ConsistencyDelayMetricRepository consistencyDelayMetricRepo;
	private final AdaptiveDelayCalculator adaptiveDelayCalculator;
	private final RestTemplate restTemplate;

	@Value("${robot.maestro.base-url}")
	private String maestroBaseUrl;

	/**
	 * Exporta todas as execuções de workflows para CSV.
	 *
	 * GET /metrics/export/workflows
	 *
	 * @return CSV file
	 */
	@GetMapping("/export/workflows")
	public ResponseEntity<String> exportWorkflows() {
		log.info("GET /metrics/export/workflows");

		try {
			String csv = csvExportService.exportWorkflowExecutions();

			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.parseMediaType("text/csv"));
			headers.setContentDispositionFormData("attachment", "workflow-executions.csv");

			log.info("Exportação de workflows concluída");
			return new ResponseEntity<>(csv, headers, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar workflows: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar workflows: " + e.getMessage());
		}
	}

	/**
	 * Exporta todos os steps para CSV.
	 *
	 * GET /metrics/export/steps
	 *
	 * @return CSV file
	 */
	@GetMapping("/export/steps")
	public ResponseEntity<String> exportSteps() {
		log.info("GET /metrics/export/steps");

		try {
			String csv = csvExportService.exportStepExecutions();

			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.parseMediaType("text/csv"));
			headers.setContentDispositionFormData("attachment", "step-executions.csv");

			log.info("Exportação de steps concluída");
			return new ResponseEntity<>(csv, headers, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar steps: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar steps: " + e.getMessage());
		}
	}

	/**
	 * Exporta métricas agregadas para CSV.
	 *
	 * GET /metrics/export/aggregates
	 *
	 * @return CSV file
	 */
	@GetMapping("/export/aggregates")
	public ResponseEntity<String> exportAggregates() {
		log.info("GET /metrics/export/aggregates");

		try {
			String csv = csvExportService.exportAggregateMetrics();

			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.parseMediaType("text/csv"));
			headers.setContentDispositionFormData("attachment", "workflow-aggregate-metrics.csv");

			log.info("Exportação de aggregate metrics concluída");
			return new ResponseEntity<>(csv, headers, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar aggregate metrics: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar aggregate metrics: " + e.getMessage());
		}
	}

	/**
	 * Consulta métricas de um workflow específico.
	 *
	 * GET /metrics/workflows/{workflowName}
	 *
	 * @param workflowName Nome do workflow
	 * @return Métricas do workflow
	 */
	@GetMapping("/workflows/{workflowName}")
	public ResponseEntity<Map<String, Object>> getWorkflowMetrics(@PathVariable String workflowName) {
		log.info("GET /metrics/workflows/{}", workflowName);

		try {
			// Buscar métricas agregadas
			WorkflowAggregateMetric aggregateMetric = aggregateMetricRepo.findById(workflowName).orElse(null);

			if (aggregateMetric == null) {
				Map<String, Object> error = new HashMap<>();
				error.put("status", "NOT_FOUND");
				error.put("message", "Nenhuma métrica encontrada para workflow: " + workflowName);
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
			}

			// Buscar últimas execuções
			List<WorkflowExecutionMetric> recentExecutions = workflowMetricRepo
					.findByWorkflowNameOrderByCreatedAtDesc(workflowName)
					.stream()
					.limit(10)
					.toList();

			// Construir resposta
			Map<String, Object> response = new HashMap<>();
			response.put("workflowName", workflowName);
			response.put("aggregateMetrics", aggregateMetric);
			response.put("recentExecutions", recentExecutions);

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar métricas do workflow {}: {}", workflowName, e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao consultar métricas: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta todas as requisições HTTP para CSV.
	 *
	 * GET /metrics/export/http-requests
	 *
	 * CICLO 10: Métricas HTTP Detalhadas
	 *
	 * @return CSV file
	 */
	@GetMapping("/export/http-requests")
	public ResponseEntity<String> exportHttpRequests() {
		log.info("GET /metrics/export/http-requests");

		try {
			String csv = csvExportService.exportHttpRequests();

			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.parseMediaType("text/csv"));
			headers.setContentDispositionFormData("attachment", "http-requests.csv");

			log.info("Exportação de HTTP requests concluída");
			return new ResponseEntity<>(csv, headers, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar HTTP requests: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar HTTP requests: " + e.getMessage());
		}
	}

	/**
	 * Dashboard consolidado de métricas.
	 *
	 * GET /metrics/dashboard
	 *
	 * @return Dashboard com estatísticas gerais
	 */
	@GetMapping("/dashboard")
	public ResponseEntity<Map<String, Object>> getDashboard() {
		log.info("GET /metrics/dashboard");

		try {
			// Métricas agregadas
			List<WorkflowAggregateMetric> allAggregates = aggregateMetricRepo.findAll();

			// Últimas execuções
			List<WorkflowExecutionMetric> recentExecutions = workflowMetricRepo.findTop10ByOrderByCreatedAtDesc();

			// Estatísticas gerais
			long totalExecutions = workflowMetricRepo.count();
			long totalWorkflows = allAggregates.size();

			long totalSuccess = allAggregates.stream()
					.mapToLong(WorkflowAggregateMetric::getSuccessCount)
					.sum();

			long totalFailed = allAggregates.stream()
					.mapToLong(WorkflowAggregateMetric::getFailedCount)
					.sum();

			double globalSuccessRate = totalExecutions > 0
					? (totalSuccess * 100.0) / totalExecutions
					: 0.0;

			// Workflows mais executados
			List<WorkflowAggregateMetric> mostExecuted = aggregateMetricRepo
					.findAllByOrderByTotalExecutionsDesc()
					.stream()
					.limit(5)
					.toList();

			// Workflows com maior taxa de falha
			List<WorkflowAggregateMetric> highestFailure = aggregateMetricRepo
					.findAllByOrderBySuccessRateAsc()
					.stream()
					.filter(w -> w.getTotalExecutions() >= 3) // Mínimo 3 execuções para ser relevante
					.limit(5)
					.toList();

			// Construir resposta
			Map<String, Object> response = new HashMap<>();
			response.put("totalExecutions", totalExecutions);
			response.put("totalWorkflows", totalWorkflows);
			response.put("totalSuccess", totalSuccess);
			response.put("totalFailed", totalFailed);
			response.put("globalSuccessRate", String.format("%.2f%%", globalSuccessRate));
			response.put("recentExecutions", recentExecutions);
			response.put("mostExecutedWorkflows", mostExecuted);
			response.put("highestFailureWorkflows", highestFailure);

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao gerar dashboard: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao gerar dashboard: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta todas as métricas de consistency delay para CSV.
	 *
	 * GET /metrics/export/consistency-delays
	 *
	 * CICLO 13: Adaptive Consistency Delay
	 *
	 * @return CSV file
	 */
	@GetMapping("/export/consistency-delays")
	public ResponseEntity<String> exportConsistencyDelays() {
		log.info("GET /metrics/export/consistency-delays");

		try {
			String csv = csvExportService.exportConsistencyDelays();

			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.parseMediaType("text/csv"));
			headers.setContentDispositionFormData("attachment", "consistency-delays.csv");

			log.info("Exportação de consistency delays concluída");
			return new ResponseEntity<>(csv, headers, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar consistency delays: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar consistency delays: " + e.getMessage());
		}
	}

	/**
	 * Consulta estatísticas de consistency delay (delay adaptativo).
	 *
	 * GET /metrics/consistency/delays
	 *
	 * Retorna estatísticas agregadas por bounded context e aggregate:
	 * - Delay médio (avg)
	 * - Mediana (p50)
	 * - Percentil 95 (p95)
	 * - Taxa de sucesso na primeira tentativa
	 * - Delay sugerido para próximas validações
	 *
	 * CICLO 13: Adaptive Consistency Delay
	 *
	 * @return Estatísticas de consistency delay
	 */
	@GetMapping("/consistency/delays")
	public ResponseEntity<Map<String, Object>> getConsistencyDelays() {
		log.info("GET /metrics/consistency/delays");

		try {
			// Buscar estatísticas agregadas (últimos N minutos configurados)
			java.time.Instant since = java.time.Instant.now().minusSeconds(5 * 60); // Últimos 5 min
			List<Object[]> aggregateStats = consistencyDelayMetricRepo.findAggregateStatistics(since);

			// Converter para formato legível
			List<Map<String, Object>> statistics = new java.util.ArrayList<>();
			for (Object[] row : aggregateStats) {
				String boundedContext = (String) row[0];
				String aggregateName = (String) row[1];
				Double avgDelay = (Double) row[2];
				Double minDelay = (Double) row[3];
				Double maxDelay = (Double) row[4];
				Long count = (Long) row[5];

				// Buscar estatísticas detalhadas
				AdaptiveDelayCalculator.DelayStatistics stats = adaptiveDelayCalculator.getDelayStatistics(
						boundedContext, aggregateName);

				Map<String, Object> entry = new HashMap<>();
				entry.put("boundedContext", boundedContext);
				entry.put("aggregateName", aggregateName);
				entry.put("avgDelayMs", avgDelay != null ? avgDelay.longValue() : null);
				entry.put("minDelayMs", minDelay != null ? minDelay.longValue() : null);
				entry.put("maxDelayMs", maxDelay != null ? maxDelay.longValue() : null);
				entry.put("p50DelayMs", stats.getP50DelayMs());
				entry.put("p95DelayMs", stats.getP95DelayMs());
				entry.put("firstAttemptSuccessRate", String.format("%.2f%%", stats.getFirstAttemptSuccessRate()));
				entry.put("suggestedDelayMs", stats.getSuggestedDelayMs());
				entry.put("sampleCount", count);

				statistics.add(entry);
			}

			// Métricas recentes (últimas 20)
			List<ConsistencyDelayMetric> recentMetrics = consistencyDelayMetricRepo.findAll()
					.stream()
					.sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
					.limit(20)
					.toList();

			// Construir resposta
			Map<String, Object> response = new HashMap<>();
			response.put("statistics", statistics);
			response.put("recentMetrics", recentMetrics);
			response.put("lookbackMinutes", 5);
			response.put("totalMetrics", consistencyDelayMetricRepo.count());

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao consultar estatísticas de consistency delay: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao consultar estatísticas: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	// ========== Maestro Metrics Proxy Endpoints ==========

	/**
	 * Busca métricas HTTP do Maestro (todas).
	 *
	 * GET /metrics/maestro/http
	 *
	 * Faz proxy para o endpoint do Maestro: GET /metrics/http
	 *
	 * @return Lista de métricas HTTP do Maestro
	 */
	@GetMapping("/maestro/http")
	public ResponseEntity<?> getMaestroHttpMetrics() {
		log.info("GET /metrics/maestro/http - Proxy para Maestro");

		try {
			String url = maestroBaseUrl + "/metrics/http";
			ResponseEntity<List> response = restTemplate.getForEntity(url, List.class);

			log.info("Métricas HTTP do Maestro retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do Maestro: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do Maestro: " + e.getMessage());
			error.put("maestroUrl", maestroBaseUrl + "/metrics/http");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca resumo agregado das métricas HTTP do Maestro.
	 *
	 * GET /metrics/maestro/http/summary
	 *
	 * Faz proxy para o endpoint do Maestro: GET /metrics/http/summary
	 *
	 * @return Resumo agregado (totalRequests, successCount, errorCount, avgDurationMs, etc)
	 */
	@GetMapping("/maestro/http/summary")
	public ResponseEntity<?> getMaestroHttpSummary() {
		log.info("GET /metrics/maestro/http/summary - Proxy para Maestro");

		try {
			String url = maestroBaseUrl + "/metrics/http/summary";
			ResponseEntity<Map> response = restTemplate.getForEntity(url, Map.class);

			log.info("Resumo de métricas HTTP do Maestro retornado: {} requisições totais",
					response.getBody() != null ? response.getBody().get("totalRequests") : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar resumo de métricas HTTP do Maestro: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar resumo do Maestro: " + e.getMessage());
			error.put("maestroUrl", maestroBaseUrl + "/metrics/http/summary");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca métricas HTTP do Maestro filtradas por intervalo de tempo.
	 *
	 * GET /metrics/maestro/http/range?start=YYYY-MM-DDTHH:mm:ssZ&end=YYYY-MM-DDTHH:mm:ssZ
	 *
	 * Faz proxy para o endpoint do Maestro: GET /metrics/http/range
	 *
	 * @param start Timestamp de início (ISO-8601 format)
	 * @param end Timestamp de fim (ISO-8601 format)
	 * @return Lista de métricas HTTP no intervalo especificado
	 */
	@GetMapping("/maestro/http/range")
	public ResponseEntity<?> getMaestroHttpMetricsByRange(
			@RequestParam String start,
			@RequestParam String end) {
		log.info("GET /metrics/maestro/http/range?start={}&end={} - Proxy para Maestro", start, end);

		try {
			String url = maestroBaseUrl + "/metrics/http/range?start=" + start + "&end=" + end;
			ResponseEntity<List> response = restTemplate.getForEntity(url, List.class);

			log.info("Métricas HTTP do Maestro (range) retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do Maestro (range): {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do Maestro (range): " + e.getMessage());
			error.put("maestroUrl", maestroBaseUrl + "/metrics/http/range");
			error.put("start", start);
			error.put("end", end);

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta métricas HTTP do Maestro para CSV.
	 *
	 * GET /metrics/maestro/http/export
	 *
	 * Faz proxy para o endpoint do Maestro: GET /metrics/http/export
	 *
	 * @return CSV file
	 */
	@GetMapping("/maestro/http/export")
	public ResponseEntity<String> exportMaestroHttpMetrics() {
		log.info("GET /metrics/maestro/http/export - Proxy para Maestro");

		try {
			String url = maestroBaseUrl + "/metrics/http/export";
			ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);

			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.parseMediaType("text/csv"));
			headers.setContentDispositionFormData("attachment", "maestro-http-metrics.csv");

			log.info("Métricas HTTP do Maestro exportadas para CSV");

			return new ResponseEntity<>(response.getBody(), headers, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar métricas HTTP do Maestro: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar métricas do Maestro: " + e.getMessage());
		}
	}

	// ========== Persistence-CRS Metrics Proxy Endpoints ==========

	@Value("${robot.persistence-crs.base-url}")
	private String persistenceCrsBaseUrl;

	/**
	 * Busca métricas HTTP do persistence-crs (todas).
	 *
	 * GET /metrics/persistence-crs/http
	 *
	 * Faz proxy para o endpoint do persistence-crs: GET /metrics/http
	 *
	 * @return Lista de métricas HTTP do persistence-crs
	 */
	@GetMapping("/persistence-crs/http")
	public ResponseEntity<?> getPersistenceCrsHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-crs/http - Proxy para Persistence-CRS (tenantId={})", tenantId);

		try {
			String url = persistenceCrsBaseUrl + "/metrics/http";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do Persistence-CRS retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do Persistence-CRS: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do Persistence-CRS: " + e.getMessage());
			error.put("persistenceCrsUrl", persistenceCrsBaseUrl + "/metrics/http");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca resumo agregado das métricas HTTP do persistence-crs.
	 *
	 * GET /metrics/persistence-crs/http/summary
	 *
	 * Faz proxy para o endpoint do persistence-crs: GET /metrics/http/summary
	 *
	 * @return Resumo agregado (totalRequests, successCount, errorCount, avgDurationMs, etc)
	 */
	@GetMapping("/persistence-crs/http/summary")
	public ResponseEntity<?> getPersistenceCrsHttpSummary(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-crs/http/summary - Proxy para Persistence-CRS (tenantId={})", tenantId);

		try {
			String url = persistenceCrsBaseUrl + "/metrics/http/summary";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, entity, Map.class);

			log.info("Resumo de métricas HTTP do Persistence-CRS retornado: {} requisições totais",
					response.getBody() != null ? response.getBody().get("totalRequests") : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar resumo de métricas HTTP do Persistence-CRS: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar resumo do Persistence-CRS: " + e.getMessage());
			error.put("persistenceCrsUrl", persistenceCrsBaseUrl + "/metrics/http/summary");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca métricas HTTP do persistence-crs filtradas por intervalo de tempo.
	 *
	 * GET /metrics/persistence-crs/http/range?start=YYYY-MM-DDTHH:mm:ssZ&end=YYYY-MM-DDTHH:mm:ssZ
	 *
	 * Faz proxy para o endpoint do persistence-crs: GET /metrics/http/range
	 *
	 * @param start Timestamp de início (ISO-8601 format)
	 * @param end Timestamp de fim (ISO-8601 format)
	 * @return Lista de métricas HTTP no intervalo especificado
	 */
	@GetMapping("/persistence-crs/http/range")
	public ResponseEntity<?> getPersistenceCrsHttpMetricsByRange(
			@RequestParam String start,
			@RequestParam String end,
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-crs/http/range?start={}&end={} - Proxy para Persistence-CRS (tenantId={})", start, end, tenantId);

		try {
			String url = persistenceCrsBaseUrl + "/metrics/http/range?start=" + start + "&end=" + end;

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do Persistence-CRS (range) retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do Persistence-CRS (range): {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do Persistence-CRS (range): " + e.getMessage());
			error.put("persistenceCrsUrl", persistenceCrsBaseUrl + "/metrics/http/range");
			error.put("start", start);
			error.put("end", end);

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta métricas HTTP do persistence-crs para CSV.
	 *
	 * GET /metrics/persistence-crs/http/export
	 *
	 * Faz proxy para o endpoint do persistence-crs: GET /metrics/http/export
	 *
	 * @return CSV file
	 */
	@GetMapping("/persistence-crs/http/export")
	public ResponseEntity<String> exportPersistenceCrsHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-crs/http/export - Proxy para Persistence-CRS (tenantId={})", tenantId);

		try {
			String url = persistenceCrsBaseUrl + "/metrics/http/export";

			HttpHeaders requestHeaders = new HttpHeaders();
			requestHeaders.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(requestHeaders);

			ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);

			HttpHeaders responseHeaders = new HttpHeaders();
			responseHeaders.setContentType(MediaType.parseMediaType("text/csv"));
			responseHeaders.setContentDispositionFormData("attachment", "persistence-crs-http-metrics.csv");

			log.info("Métricas HTTP do Persistence-CRS exportadas para CSV");

			return new ResponseEntity<>(response.getBody(), responseHeaders, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar métricas HTTP do Persistence-CRS: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar métricas do Persistence-CRS: " + e.getMessage());
		}
	}

	// ========== Persistence-Q Metrics Proxy Endpoints ==========

	@Value("${robot.persistence-q.base-url}")
	private String persistenceQBaseUrl;

	@Value("${robot.ecom-atendimento.base-url}")
	private String ecomAtendimentoBaseUrl;

	@Value("${robot.ecom-atendimento-projection.base-url}")
	private String ecomAtendimentoProjectionBaseUrl;

	/**
	 * Busca métricas HTTP do persistence-q (todas).
	 *
	 * GET /metrics/persistence-q/http
	 *
	 * Faz proxy para o endpoint do persistence-q: GET /metrics/http
	 *
	 * @return Lista de métricas HTTP do persistence-q
	 */
	@GetMapping("/persistence-q/http")
	public ResponseEntity<?> getPersistenceQHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-q/http - Proxy para Persistence-Q (tenantId={})", tenantId);

		try {
			String url = persistenceQBaseUrl + "/metrics/http";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do Persistence-Q retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do Persistence-Q: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do Persistence-Q: " + e.getMessage());
			error.put("persistenceQUrl", persistenceQBaseUrl + "/metrics/http");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca resumo agregado das métricas HTTP do persistence-q.
	 *
	 * GET /metrics/persistence-q/http/summary
	 *
	 * Faz proxy para o endpoint do persistence-q: GET /metrics/http/summary
	 *
	 * @return Resumo agregado (totalRequests, successCount, errorCount, avgDurationMs, etc)
	 */
	@GetMapping("/persistence-q/http/summary")
	public ResponseEntity<?> getPersistenceQHttpSummary(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-q/http/summary - Proxy para Persistence-Q (tenantId={})", tenantId);

		try {
			String url = persistenceQBaseUrl + "/metrics/http/summary";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, entity, Map.class);

			log.info("Resumo de métricas HTTP do Persistence-Q retornado: {} requisições totais",
					response.getBody() != null ? response.getBody().get("totalRequests") : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar resumo de métricas HTTP do Persistence-Q: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar resumo do Persistence-Q: " + e.getMessage());
			error.put("persistenceQUrl", persistenceQBaseUrl + "/metrics/http/summary");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca métricas HTTP do persistence-q filtradas por intervalo de tempo.
	 *
	 * GET /metrics/persistence-q/http/range?start=YYYY-MM-DDTHH:mm:ssZ&end=YYYY-MM-DDTHH:mm:ssZ
	 *
	 * Faz proxy para o endpoint do persistence-q: GET /metrics/http/range
	 *
	 * @param start Timestamp de início (ISO-8601 format)
	 * @param end Timestamp de fim (ISO-8601 format)
	 * @return Lista de métricas HTTP no intervalo especificado
	 */
	@GetMapping("/persistence-q/http/range")
	public ResponseEntity<?> getPersistenceQHttpMetricsByRange(
			@RequestParam String start,
			@RequestParam String end,
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-q/http/range?start={}&end={} - Proxy para Persistence-Q (tenantId={})", start, end, tenantId);

		try {
			String url = persistenceQBaseUrl + "/metrics/http/range?start=" + start + "&end=" + end;

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do Persistence-Q (range) retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do Persistence-Q (range): {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do Persistence-Q (range): " + e.getMessage());
			error.put("persistenceQUrl", persistenceQBaseUrl + "/metrics/http/range");
			error.put("start", start);
			error.put("end", end);

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta métricas HTTP do persistence-q para CSV.
	 *
	 * GET /metrics/persistence-q/http/export
	 *
	 * Faz proxy para o endpoint do persistence-q: GET /metrics/http/export
	 *
	 * @return CSV file
	 */
	@GetMapping("/persistence-q/http/export")
	public ResponseEntity<String> exportPersistenceQHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/persistence-q/http/export - Proxy para Persistence-Q (tenantId={})", tenantId);

		try {
			String url = persistenceQBaseUrl + "/metrics/http/export";

			HttpHeaders requestHeaders = new HttpHeaders();
			requestHeaders.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(requestHeaders);

			ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);

			HttpHeaders responseHeaders = new HttpHeaders();
			responseHeaders.setContentType(MediaType.parseMediaType("text/csv"));
			responseHeaders.setContentDispositionFormData("attachment", "persistence-q-http-metrics.csv");

			log.info("Métricas HTTP do Persistence-Q exportadas para CSV");

			return new ResponseEntity<>(response.getBody(), responseHeaders, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar métricas HTTP do Persistence-Q: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar métricas do Persistence-Q: " + e.getMessage());
		}
	}

	// ========== ecom.atendimento Metrics Proxy Endpoints ==========

	/**
	 * Busca métricas HTTP do ecom.atendimento (todas).
	 *
	 * GET /metrics/ecom-atendimento/http
	 *
	 * Faz proxy para o endpoint do ecom.atendimento: GET /metrics/http
	 *
	 * @return Lista de métricas HTTP do ecom.atendimento
	 */
	@GetMapping("/ecom-atendimento/http")
	public ResponseEntity<?> getEcomAtendimentoHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento/http - Proxy para ecom.atendimento (tenantId={})", tenantId);

		try {
			String url = ecomAtendimentoBaseUrl + "/metrics/http";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do ecom.atendimento retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do ecom.atendimento: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do ecom.atendimento: " + e.getMessage());
			error.put("ecomAtendimentoUrl", ecomAtendimentoBaseUrl + "/metrics/http");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca resumo agregado das métricas HTTP do ecom.atendimento.
	 *
	 * GET /metrics/ecom-atendimento/http/summary
	 *
	 * Faz proxy para o endpoint do ecom.atendimento: GET /metrics/http/summary
	 *
	 * @return Resumo agregado (totalRequests, successCount, errorCount, avgDurationMs, etc)
	 */
	@GetMapping("/ecom-atendimento/http/summary")
	public ResponseEntity<?> getEcomAtendimentoHttpSummary(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento/http/summary - Proxy para ecom.atendimento (tenantId={})", tenantId);

		try {
			String url = ecomAtendimentoBaseUrl + "/metrics/http/summary";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, entity, Map.class);

			log.info("Resumo de métricas HTTP do ecom.atendimento retornado: {} requisições totais",
					response.getBody() != null ? response.getBody().get("totalRequests") : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar resumo de métricas HTTP do ecom.atendimento: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar resumo do ecom.atendimento: " + e.getMessage());
			error.put("ecomAtendimentoUrl", ecomAtendimentoBaseUrl + "/metrics/http/summary");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca métricas HTTP do ecom.atendimento filtradas por intervalo de tempo.
	 *
	 * GET /metrics/ecom-atendimento/http/range?start=YYYY-MM-DDTHH:mm:ssZ&end=YYYY-MM-DDTHH:mm:ssZ
	 *
	 * Faz proxy para o endpoint do ecom.atendimento: GET /metrics/http/range
	 *
	 * @param start Timestamp de início (ISO-8601 format)
	 * @param end Timestamp de fim (ISO-8601 format)
	 * @return Lista de métricas HTTP no intervalo especificado
	 */
	@GetMapping("/ecom-atendimento/http/range")
	public ResponseEntity<?> getEcomAtendimentoHttpMetricsByRange(
			@RequestParam String start,
			@RequestParam String end,
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento/http/range?start={}&end={} - Proxy para ecom.atendimento (tenantId={})", start, end, tenantId);

		try {
			String url = ecomAtendimentoBaseUrl + "/metrics/http/range?start=" + start + "&end=" + end;

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do ecom.atendimento (range) retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do ecom.atendimento (range): {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do ecom.atendimento (range): " + e.getMessage());
			error.put("ecomAtendimentoUrl", ecomAtendimentoBaseUrl + "/metrics/http/range");
			error.put("start", start);
			error.put("end", end);

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta métricas HTTP do ecom.atendimento para CSV.
	 *
	 * GET /metrics/ecom-atendimento/http/export
	 *
	 * Faz proxy para o endpoint do ecom.atendimento: GET /metrics/http/export
	 *
	 * @return CSV file
	 */
	@GetMapping("/ecom-atendimento/http/export")
	public ResponseEntity<String> exportEcomAtendimentoHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento/http/export - Proxy para ecom.atendimento (tenantId={})", tenantId);

		try {
			String url = ecomAtendimentoBaseUrl + "/metrics/http/export";

			HttpHeaders requestHeaders = new HttpHeaders();
			requestHeaders.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(requestHeaders);

			ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);

			HttpHeaders responseHeaders = new HttpHeaders();
			responseHeaders.setContentType(MediaType.parseMediaType("text/csv"));
			responseHeaders.setContentDispositionFormData("attachment", "ecom-atendimento-http-metrics.csv");

			log.info("Métricas HTTP do ecom.atendimento exportadas para CSV");

			return new ResponseEntity<>(response.getBody(), responseHeaders, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar métricas HTTP do ecom.atendimento: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar métricas do ecom.atendimento: " + e.getMessage());
		}
	}

	// ========== ecom.atendimento.projection Metrics Proxy Endpoints ==========

	/**
	 * Busca métricas HTTP do ecom.atendimento.projection (todas).
	 *
	 * GET /metrics/ecom-atendimento-projection/http
	 *
	 * Faz proxy para o endpoint do ecom.atendimento.projection: GET /metrics/http
	 *
	 * @return Lista de métricas HTTP do ecom.atendimento.projection
	 */
	@GetMapping("/ecom-atendimento-projection/http")
	public ResponseEntity<?> getEcomAtendimentoProjectionHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento-projection/http - Proxy para ecom.atendimento.projection (tenantId={})", tenantId);

		try {
			String url = ecomAtendimentoProjectionBaseUrl + "/metrics/http";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do ecom.atendimento.projection retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do ecom.atendimento.projection: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do ecom.atendimento.projection: " + e.getMessage());
			error.put("ecomAtendimentoProjectionUrl", ecomAtendimentoProjectionBaseUrl + "/metrics/http");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca resumo agregado das métricas HTTP do ecom.atendimento.projection.
	 *
	 * GET /metrics/ecom-atendimento-projection/http/summary
	 *
	 * Faz proxy para o endpoint do ecom.atendimento.projection: GET /metrics/http/summary
	 *
	 * @return Resumo agregado (totalRequests, successCount, errorCount, avgDurationMs, etc)
	 */
	@GetMapping("/ecom-atendimento-projection/http/summary")
	public ResponseEntity<?> getEcomAtendimentoProjectionHttpSummary(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento-projection/http/summary - Proxy para ecom.atendimento.projection (tenantId={})", tenantId);

		try {
			String url = ecomAtendimentoProjectionBaseUrl + "/metrics/http/summary";

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, entity, Map.class);

			log.info("Resumo de métricas HTTP do ecom.atendimento.projection retornado: {} requisições totais",
					response.getBody() != null ? response.getBody().get("totalRequests") : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar resumo de métricas HTTP do ecom.atendimento.projection: {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar resumo do ecom.atendimento.projection: " + e.getMessage());
			error.put("ecomAtendimentoProjectionUrl", ecomAtendimentoProjectionBaseUrl + "/metrics/http/summary");

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Busca métricas HTTP do ecom.atendimento.projection filtradas por intervalo de tempo.
	 *
	 * GET /metrics/ecom-atendimento-projection/http/range?start=YYYY-MM-DDTHH:mm:ssZ&end=YYYY-MM-DDTHH:mm:ssZ
	 *
	 * Faz proxy para o endpoint do ecom.atendimento.projection: GET /metrics/http/range
	 *
	 * @param start Timestamp de início (ISO-8601 format)
	 * @param end Timestamp de fim (ISO-8601 format)
	 * @return Lista de métricas HTTP no intervalo especificado
	 */
	@GetMapping("/ecom-atendimento-projection/http/range")
	public ResponseEntity<?> getEcomAtendimentoProjectionHttpMetricsByRange(
			@RequestParam String start,
			@RequestParam String end,
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento-projection/http/range?start={}&end={} - Proxy para ecom.atendimento.projection (tenantId={})", start, end, tenantId);

		try {
			String url = ecomAtendimentoProjectionBaseUrl + "/metrics/http/range?start=" + start + "&end=" + end;

			HttpHeaders headers = new HttpHeaders();
			headers.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);

			log.info("Métricas HTTP do ecom.atendimento.projection (range) retornadas: {} métricas",
					response.getBody() != null ? response.getBody().size() : 0);

			return response;

		} catch (Exception e) {
			log.error("Erro ao buscar métricas HTTP do ecom.atendimento.projection (range): {}", e.getMessage(), e);

			Map<String, Object> error = new HashMap<>();
			error.put("status", "ERROR");
			error.put("message", "Erro ao buscar métricas do ecom.atendimento.projection (range): " + e.getMessage());
			error.put("ecomAtendimentoProjectionUrl", ecomAtendimentoProjectionBaseUrl + "/metrics/http/range");
			error.put("start", start);
			error.put("end", end);

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
		}
	}

	/**
	 * Exporta métricas HTTP do ecom.atendimento.projection para CSV.
	 *
	 * GET /metrics/ecom-atendimento-projection/http/export
	 *
	 * Faz proxy para o endpoint do ecom.atendimento.projection: GET /metrics/http/export
	 *
	 * @return CSV file
	 */
	@GetMapping("/ecom-atendimento-projection/http/export")
	public ResponseEntity<String> exportEcomAtendimentoProjectionHttpMetrics(
			@RequestParam(defaultValue = "9d77f828-5e8c-4807-b554-5a29e85fc37f") String tenantId) {
		log.info("GET /metrics/ecom-atendimento-projection/http/export - Proxy para ecom.atendimento.projection (tenantId={})", tenantId);

		try {
			String url = ecomAtendimentoProjectionBaseUrl + "/metrics/http/export";

			HttpHeaders requestHeaders = new HttpHeaders();
			requestHeaders.set("X-Tenant-Id", tenantId);
			HttpEntity<Void> entity = new HttpEntity<>(requestHeaders);

			ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);

			HttpHeaders responseHeaders = new HttpHeaders();
			responseHeaders.setContentType(MediaType.parseMediaType("text/csv"));
			responseHeaders.setContentDispositionFormData("attachment", "ecom-atendimento-projection-http-metrics.csv");

			log.info("Métricas HTTP do ecom.atendimento.projection exportadas para CSV");

			return new ResponseEntity<>(response.getBody(), responseHeaders, HttpStatus.OK);

		} catch (Exception e) {
			log.error("Erro ao exportar métricas HTTP do ecom.atendimento.projection: {}", e.getMessage(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
					.body("Erro ao exportar métricas do ecom.atendimento.projection: " + e.getMessage());
		}
	}
}
