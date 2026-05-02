package com.yc.robot.core.service;

import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;	
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yc.robot.core.domain.metrics.HttpRequestMetric;
import com.yc.robot.core.domain.monitoring.ClusterSnapshot;
import com.yc.robot.core.domain.timeline.TimelineBatchExecution;
import com.yc.robot.core.repository.ClusterSnapshotRepository;
import com.yc.robot.core.repository.HttpRequestMetricRepository;
// Importar ambos CsvExportServices com nomes qualificados

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Serviço de exportação completa de dados de timeline.
 *
 * Responsabilidades:
 * - Criar estrutura de pastas results/{timeline-id-prefix}/
 * - Exportar cluster metrics (CSV)
 * - Exportar HTTP metrics locais (exp-robot)
 * - Buscar e salvar HTTP metrics externas (maestro, persistence-crs, persistence-q)
 * - Exportar timeline execution (JSON)
 * - Gerar METADATA.md
 *
 * Chamado automaticamente ao final da execução de timeline.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TimelineDataExportService {

	private final com.yc.robot.core.service.CsvExportService httpCsvExportService;
	private final Optional<com.yc.robot.core.service.monitoring.CsvExportService> clusterCsvExportService;
	private final Optional<ClusterSnapshotRepository> clusterSnapshotRepository;
	private final HttpRequestMetricRepository httpRequestMetricRepository;
	private final RestTemplate restTemplate;

	@Value("${robot.export.enabled:true}")
	private boolean exportEnabled;

	@Value("${robot.export.base-dir:./results}")
	private String baseDir;

	@Value("${robot.maestro.base-url}")
	private String maestroBaseUrl;

	@Value("${robot.persistence-crs.base-url}")
	private String persistenceCrsBaseUrl;

	@Value("${robot.persistence-q.base-url}")
	private String persistenceQBaseUrl;

	@Value("${robot.ecom-atendimento.base-url:}")
	private String ecomAtendimentoBaseUrl;

	@Value("${robot.ecom-atendimento-projection.base-url:}")
	private String ecomAtendimentoProjectionBaseUrl;

	@Value("${robot.ecom-suporte.base-url:}")
	private String ecomSuporteBaseUrl;

	private static final DateTimeFormatter BR_DATETIME_FORMATTER =
			DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneId.systemDefault());

	// ObjectMapper configurado via @PostConstruct
	private ObjectMapper objectMapper;

	@jakarta.annotation.PostConstruct
	public void init() {
		// Configurar ObjectMapper para JSON pretty-print
		this.objectMapper = new ObjectMapper();
		this.objectMapper.registerModule(new JavaTimeModule());
		this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
		this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
	}

	/**
	 * Exporta todos os dados da timeline.
	 *
	 * Entry point principal.
	 *
	 * @param execution TimelineBatchExecution completada
	 */
	public void exportTimelineData(TimelineBatchExecution execution) {
		if (!exportEnabled) {
			log.info("Export de timeline desabilitado (robot.export.enabled=false)");
			return;
		}

		if (execution == null) {
			log.warn("Execution é null, pulando export");
			return;
		}

		String timelineId = execution.getTimelineId();
		log.info("Iniciando export completo de timeline: timelineId={}", timelineId);

		try {
			// 1. Criar estrutura de pastas
			Path timelineDir = createDirectoryStructure(timelineId);

			// 2. Exportar cluster metrics
			exportClusterMetrics(timelineId, timelineDir);

			// 3. Exportar HTTP metrics (exp-robot) - FILTRADO por timeline
			exportHttpMetrics(execution, timelineDir);

			// 4. Exportar HTTP metrics externas
			exportExternalHttpMetrics(execution, timelineDir);

			// 5. Exportar timeline execution JSON
			exportTimelineJson(execution, timelineDir);

			// 6. Gerar METADATA.md
			generateMetadata(execution, timelineDir);

			log.info("Export completo concluído com sucesso: timelineId={}, diretório={}",
					timelineId, timelineDir);

		} catch (Exception e) {
			log.error("Erro ao exportar dados da timeline {}: {}", timelineId, e.getMessage(), e);
		}
	}

	/**
	 * Cria estrutura de pastas para a timeline.
	 *
	 * Estrutura:
	 * results/{timeline-id-prefix}/
	 * ├── cluster-metrics/
	 * ├── http-metrics/
	 * ├── timeline-execution.json
	 * └── METADATA.md
	 *
	 * @param timelineId ID completo da timeline
	 * @return Path para diretório base da timeline
	 */
	private Path createDirectoryStructure(String timelineId) throws Exception {
		// Usar primeiros 8 caracteres do UUID como prefix
		String prefix = timelineId.length() >= 8 ? timelineId.substring(0, 8) : timelineId;

		Path timelineDir = Paths.get(baseDir, prefix);
		Path clusterMetricsDir = timelineDir.resolve("cluster-metrics");
		Path httpMetricsDir = timelineDir.resolve("http-metrics");

		Files.createDirectories(clusterMetricsDir);
		Files.createDirectories(httpMetricsDir);

		log.debug("Estrutura de pastas criada: {}", timelineDir);
		return timelineDir;
	}

	/**
	 * Exporta cluster metrics (reutiliza CsvExportService existente).
	 *
	 * Move CSVs exportados para subpasta cluster-metrics/
	 */
	private void exportClusterMetrics(String timelineId, Path timelineDir) {
		if (clusterCsvExportService.isEmpty() || clusterSnapshotRepository.isEmpty()) {
			log.info("Cluster monitoring desabilitado, pulando export de cluster metrics");
			return;
		}

		try {
			log.debug("Exportando cluster metrics para timeline: {}", timelineId);

			// Buscar snapshots
			List<ClusterSnapshot> snapshots = clusterSnapshotRepository.get().findByTimelineId(timelineId);

			if (snapshots.isEmpty()) {
				log.warn("Nenhum snapshot de cluster encontrado para timeline: {}", timelineId);
				return;
			}

			// CsvExportService já salva os arquivos em export-dir configurado
			// Precisamos movê-los para cluster-metrics/
			clusterCsvExportService.get().exportSnapshots(timelineId, snapshots);

			// Mover arquivos para cluster-metrics/
			moveClusterCsvFiles(timelineId, timelineDir);

			log.info("Cluster metrics exportados: {} snapshots", snapshots.size());

		} catch (Exception e) {
			log.error("Erro ao exportar cluster metrics: {}", e.getMessage(), e);
		}
	}

	/**
	 * Move arquivos CSV de cluster para subpasta cluster-metrics/
	 */
	private void moveClusterCsvFiles(String timelineId, Path timelineDir) throws Exception {
		// CsvExportService salva em robot.cluster-monitoring.export-dir (padrão: /mnt/logs)
		// Precisamos mover para nossa estrutura

		String[] csvFiles = {
				timelineId + "_deployment-metrics.csv",
				timelineId + "_pod-metrics.csv",
				timelineId + "_request-rate.csv"
		};

		// Tentar mover de /mnt/logs (padrão), ./data/cluster-metrics, ou ./data
		Path[] possibleSources = {
				Paths.get("./data/cluster-metrics"),
				Paths.get("/mnt/logs"),
				Paths.get("./data"),
				Paths.get(".")
		};

		Path clusterMetricsDir = timelineDir.resolve("cluster-metrics");

		for (String csvFile : csvFiles) {
			boolean moved = false;
			for (Path sourceDir : possibleSources) {
				Path sourcePath = sourceDir.resolve(csvFile);
				if (Files.exists(sourcePath)) {
					Path destPath = clusterMetricsDir.resolve(csvFile);
					Files.move(sourcePath, destPath, StandardCopyOption.REPLACE_EXISTING);
					log.debug("Movido: {} → {}", sourcePath, destPath);
					moved = true;
					break;
				}
			}
			if (!moved) {
				log.warn("Arquivo CSV não encontrado para mover: {}", csvFile);
			}
		}
	}

	/**
	 * Exporta HTTP metrics do exp-robot (locais) filtradas por timeline.
	 *
	 * CORREÇÃO: Filtra métricas HTTP pelo intervalo de tempo da timeline
	 * para garantir isolamento de dados entre timelines.
	 *
	 * Salva em http-metrics/exp-robot-http-requests.csv
	 */
	private void exportHttpMetrics(TimelineBatchExecution execution, Path timelineDir) {
		try {
			log.debug("Exportando HTTP metrics locais (exp-robot) filtradas por timeline");

			// Verificar se timeline tem timestamps
			if (execution.getStartTime() == null || execution.getEndTime() == null) {
				log.warn("Timeline sem startTime/endTime, pulando export de HTTP metrics exp-robot");
				return;
			}

			// Buscar métricas APENAS no intervalo da timeline
			List<HttpRequestMetric> metrics = httpRequestMetricRepository
					.findByRequestTimeBetween(execution.getStartTime(), execution.getEndTime());

			if (metrics.isEmpty()) {
				log.warn("Nenhuma métrica HTTP encontrada no período da timeline");
				return;
			}

			// Gerar CSV usando método com filtro
			String csv = httpCsvExportService.exportHttpRequests(metrics);

			// Salvar em arquivo
			Path httpMetricsFile = timelineDir.resolve("http-metrics/exp-robot-http-requests.csv");
			Files.writeString(httpMetricsFile, csv);

			log.info("HTTP metrics locais exportados (filtrados por timeline): {} métricas, arquivo: {}",
					metrics.size(), httpMetricsFile);

		} catch (Exception e) {
			log.error("Erro ao exportar HTTP metrics locais: {}", e.getMessage(), e);
		}
	}

	/**
	 * Exporta HTTP metrics de serviços externos (maestro, persistence-crs, persistence-q).
	 *
	 * Filtra por intervalo de tempo da timeline (startTime → endTime).
	 *
	 * Analisa workflows executados para detectar quais plataformas foram usadas
	 * e exporta métricas de AMBAS se necessário (timeline híbrida).
	 */
	private void exportExternalHttpMetrics(TimelineBatchExecution execution, Path timelineDir) {
		if (execution.getStartTime() == null || execution.getEndTime() == null) {
			log.warn("Timeline sem startTime/endTime, pulando export de métricas externas");
			return;
		}

		String startTime = execution.getStartTime().toString();
		String endTime = execution.getEndTime().toString();

		// Analisar workflows para detectar plataformas usadas
		boolean hasYcWorkflows = hasWorkflowsWithMode(execution, "maestro");
		boolean hasEcomWorkflows = hasWorkflowsWithMode(execution, "direct");

		log.info("Plataformas detectadas: YC={}, ECOM={}", hasYcWorkflows, hasEcomWorkflows);

		if (hasYcWorkflows) {
			log.info("Timeline usou plataforma YC - exportando métricas YC");
			exportYcHttpMetrics(startTime, endTime, timelineDir);
		}

		if (hasEcomWorkflows) {
			log.info("Timeline usou plataforma ECOM - exportando métricas ECOM");
			exportEcomHttpMetrics(startTime, endTime, timelineDir);
		}

		if (!hasYcWorkflows && !hasEcomWorkflows) {
			log.warn("Nenhuma plataforma detectada - nenhuma métrica externa exportada");
		}
	}

	/**
	 * Verifica se a timeline executou workflows com um dado executionMode.
	 *
	 * CORREÇÃO: Itera nos workflows INDIVIDUAIS de cada fase, não apenas no executorType da fase.
	 * Isso permite detectar timelines híbridas com workflows "maestro" e "direct" na mesma fase.
	 */
	private boolean hasWorkflowsWithMode(TimelineBatchExecution execution, String executionMode) {
		if (execution.getPhases() == null) {
			return false;
		}

		return execution.getPhases().stream()
				.filter(phase -> phase.getScenarios() != null)
				.flatMap(phase -> phase.getScenarios().stream())
				.filter(scenario -> scenario.getWorkflow() != null)
				.filter(scenario -> scenario.getWorkflow().getConfig() != null)
				.anyMatch(scenario -> executionMode.equalsIgnoreCase(scenario.getWorkflow().getConfig().getExecutionMode()));
	}

	/**
	 * Exporta HTTP metrics da plataforma YC.
	 */
	private void exportYcHttpMetrics(String startTime, String endTime, Path timelineDir) {
		// Maestro
		exportServiceHttpMetrics("maestro", maestroBaseUrl, startTime, endTime, timelineDir, null);

		// Persistence-CRS
		exportServiceHttpMetrics("persistence-crs", persistenceCrsBaseUrl, startTime, endTime, timelineDir, "9d77f828-5e8c-4807-b554-5a29e85fc37f");

		// Persistence-Q
		exportServiceHttpMetrics("persistence-q", persistenceQBaseUrl, startTime, endTime, timelineDir, "9d77f828-5e8c-4807-b554-5a29e85fc37f");
	}

	/**
	 * Exporta HTTP metrics da plataforma ECOM.
	 */
	private void exportEcomHttpMetrics(String startTime, String endTime, Path timelineDir) {
		// ECOM Maestro
		if (maestroBaseUrl != null && !maestroBaseUrl.isEmpty()) {
			exportServiceHttpMetrics("ecom-maestro", maestroBaseUrl, startTime, endTime, timelineDir, null);
		}

		// ECOM Atendimento
		if (ecomAtendimentoBaseUrl != null && !ecomAtendimentoBaseUrl.isEmpty()) {
			exportServiceHttpMetrics("ecom-atendimento", ecomAtendimentoBaseUrl, startTime, endTime, timelineDir, "9d77f828-5e8c-4807-b554-5a29e85fc37f");
		}

		// ECOM Atendimento Projection
		if (ecomAtendimentoProjectionBaseUrl != null && !ecomAtendimentoProjectionBaseUrl.isEmpty()) {
			exportServiceHttpMetrics("ecom-atendimento-projection", ecomAtendimentoProjectionBaseUrl, startTime, endTime, timelineDir, "9d77f828-5e8c-4807-b554-5a29e85fc37f");
		}

		// ECOM Suporte
		if (ecomSuporteBaseUrl != null && !ecomSuporteBaseUrl.isEmpty()) {
			exportServiceHttpMetrics("ecom-suporte", ecomSuporteBaseUrl, startTime, endTime, timelineDir, "9d77f828-5e8c-4807-b554-5a29e85fc37f");
		}
	}

	/**
	 * Exporta HTTP metrics de um serviço específico filtrado por intervalo de tempo.
	 *
	 * IMPORTANTE: Usa endpoint /metrics/http/range com filtro de startTime e endTime
	 * para exportar APENAS métricas da timeline.
	 */
	private void exportServiceHttpMetrics(String serviceName, String baseUrl, String startTime, String endTime,
			Path timelineDir, String tenantId) {
		try {
			log.debug("Exportando HTTP metrics de {} ({}...{})", serviceName, startTime, endTime);

			// CORREÇÃO: Usar /range com filtro de tempo ao invés de /export
			String url = baseUrl + "/metrics/http/range?start=" + startTime + "&end=" + endTime;

			HttpHeaders headers = new HttpHeaders();
			if (tenantId != null) {
				headers.set("X-Tenant-Id", tenantId);
			}
			HttpEntity<Void> entity = new HttpEntity<>(headers);

			ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);

			if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
				String body = response.getBody().trim();

				// Validar se não está vazio
				if (body.isEmpty() || body.equals("[]")) {
					log.warn("Serviço {} retornou resposta vazia - pulando export", serviceName);
					return;
				}

				String csvContent;

				// CORREÇÃO: Converter JSON para CSV se necessário
				if (body.startsWith("{") || body.startsWith("[")) {
					log.info("Serviço {} retornou JSON - convertendo para CSV", serviceName);

					try {
						// Parse JSON array
						List<Map<String, Object>> jsonMetrics = objectMapper.readValue(body,
							new TypeReference<List<Map<String, Object>>>() {});

						if (jsonMetrics.isEmpty()) {
							log.warn("Serviço {} retornou lista JSON vazia - pulando export", serviceName);
							return;
						}

						// Converter para CSV
						csvContent = convertJsonMetricsToCsv(jsonMetrics);
						log.debug("JSON convertido para CSV: {} métricas", jsonMetrics.size());

					} catch (Exception e) {
						log.error("Erro ao converter JSON para CSV ({}): {} - pulando export",
								serviceName, e.getMessage());
						return;
					}
				} else {
					// Já é CSV
					csvContent = body;
				}

				Path csvFile = timelineDir.resolve("http-metrics/" + serviceName + "-http-metrics.csv");
				Files.writeString(csvFile, csvContent);
				log.info("HTTP metrics exportados de {}: {} ({} bytes)", serviceName, csvFile, csvContent.length());

			} else {
				log.warn("Falha ao buscar HTTP metrics de {}: status={}", serviceName, response.getStatusCode());
			}

		} catch (Exception e) {
			log.warn("Erro ao exportar HTTP metrics de {}: {} (continuando...)", serviceName, e.getMessage());
		}
	}

	/**
	 * Exporta timeline execution como JSON.
	 */
	private void exportTimelineJson(TimelineBatchExecution execution, Path timelineDir) {
		try {
			log.debug("Exportando timeline execution JSON");

			Path jsonFile = timelineDir.resolve("timeline-execution.json");
			objectMapper.writeValue(jsonFile.toFile(), execution);

			log.info("Timeline execution JSON exportado: {}", jsonFile);

		} catch (Exception e) {
			log.error("Erro ao exportar timeline JSON: {}", e.getMessage(), e);
		}
	}

	/**
	 * Gera METADATA.md com informações da timeline.
	 */
	private void generateMetadata(TimelineBatchExecution execution, Path timelineDir) {
		try {
			log.debug("Gerando METADATA.md");

			Path metadataFile = timelineDir.resolve("METADATA.md");

			try (BufferedWriter writer = Files.newBufferedWriter(metadataFile)) {
				writer.write("# Timeline Execution Report\n\n");

				// Header
				writer.write(String.format("**Timeline ID:** `%s`\n", execution.getTimelineId()));
				writer.write(String.format("**Timeline Name:** %s\n", execution.getTimelineName() != null ? execution.getTimelineName() : "N/A"));
				writer.write(String.format("**Namespace:** %s\n\n", detectNamespace()));

				// Execução
				writer.write("## ⏱️ Execução\n\n");
				if (execution.getStartTime() != null) {
					writer.write(String.format("- **Início:** %s\n", BR_DATETIME_FORMATTER.format(execution.getStartTime())));
				}
				if (execution.getEndTime() != null) {
					writer.write(String.format("- **Fim:** %s\n", BR_DATETIME_FORMATTER.format(execution.getEndTime())));
				}
				if (execution.getDurationMs() != null) {
					long minutes = execution.getDurationMs() / 60000;
					writer.write(String.format("- **Duração:** %d ms (~%d minutos)\n", execution.getDurationMs(), minutes));
				}
				writer.write("\n");

				// Workflows
				writer.write("## 📊 Workflows\n\n");
				writer.write(String.format("- **Total:** %d\n", execution.getTotalWorkflows()));
				writer.write(String.format("- **Completados:** %d\n", execution.getCompletedWorkflows()));
				writer.write(String.format("- **Falhados:** %d\n", execution.getFailedWorkflows()));
				writer.write(String.format("- **Taxa de Sucesso:** %.1f%%\n\n", execution.getSuccessRate()));

				// Fases
				writer.write("## 📑 Fases\n\n");
				writer.write(String.format("- **Total de Fases:** %d\n", execution.getTotalPhases()));
				long completedPhases = execution.getPhases().stream()
						.filter(p -> p.getStatus() == com.yc.robot.core.domain.timeline.PhaseStatus.COMPLETED)
						.count();
				writer.write(String.format("- **Fases Completadas:** %d\n\n", completedPhases));

				// Arquivos exportados
				writer.write("## 📁 Arquivos Exportados\n\n");
				writer.write("### Cluster Metrics\n");
				writer.write(String.format("- `cluster-metrics/%s_deployment-metrics.csv`\n", execution.getTimelineId()));
				writer.write(String.format("- `cluster-metrics/%s_pod-metrics.csv`\n", execution.getTimelineId()));
				writer.write(String.format("- `cluster-metrics/%s_request-rate.csv`\n\n", execution.getTimelineId()));

				writer.write("### HTTP Metrics\n");
				writer.write("- `http-metrics/exp-robot-http-requests.csv`\n");

				// CORREÇÃO: Listar arquivos dinamicamente ao invés de assumir plataforma
				Path httpMetricsDir = timelineDir.resolve("http-metrics");
				if (Files.exists(httpMetricsDir)) {
					try (var stream = Files.list(httpMetricsDir)) {
						stream.filter(p -> !p.getFileName().toString().equals("exp-robot-http-requests.csv"))
								.sorted()
								.forEach(p -> {
									try {
										long fileSize = Files.size(p);
										writer.write(String.format("- `http-metrics/%s` (%s)\n",
												p.getFileName(), formatFileSize(fileSize)));
									} catch (Exception e) {
										log.warn("Erro ao listar arquivo HTTP metrics: {}", p, e);
									}
								});
					} catch (Exception e) {
						log.warn("Erro ao listar http-metrics/: {}", e.getMessage());
					}
				}
				writer.write("\n");

				writer.write("### Timeline Data\n");
				writer.write("- `timeline-execution.json` (dados completos da execução)\n\n");

				writer.write("---\n\n");
				writer.write("*Gerado automaticamente por exp-robot*\n");
			}

			log.info("METADATA.md gerado: {}", metadataFile);

		} catch (Exception e) {
			log.error("Erro ao gerar METADATA.md: {}", e.getMessage(), e);
		}
	}

	/**
	 * Detecta se é plataforma ECOM ou YC (DEPRECADO - usar hasWorkflowsWithMode).
	 */
	@Deprecated
	private boolean isEcomPlatform() {
		return (ecomAtendimentoBaseUrl != null && !ecomAtendimentoBaseUrl.isEmpty()) ||
				(maestroBaseUrl != null && maestroBaseUrl.contains("ecom"));
	}

	/**
	 * Detecta namespace baseado em configuração de cluster monitoring.
	 *
	 * NOTA: Este método NÃO analisa workflows executados. Para detecção precisa
	 * de plataformas usadas numa timeline, use hasWorkflowsWithMode().
	 */
	private String detectNamespace() {
		// Tentar detectar pelo cluster monitoring namespace configurado
		if (clusterSnapshotRepository.isPresent()) {
			// Namespace está configurado em application.yml -> robot.cluster-monitoring.namespace
			// Como não temos acesso direto, usamos heurística: se ecomAtendimentoBaseUrl
			// está configurado, assume ecom-platform
			return isEcomPlatform() ? "ecom-platform" : "yc-platform";
		}
		return "yc-platform"; // default
	}

	/**
	 * Converte lista de métricas JSON para formato CSV.
	 *
	 * CORREÇÃO: Permite exportar métricas de serviços que retornam JSON
	 * ao invés de CSV direto.
	 *
	 * @param metrics Lista de métricas em formato JSON (Map)
	 * @return String CSV com header e dados
	 */
	private String convertJsonMetricsToCsv(List<Map<String, Object>> metrics) {
		if (metrics.isEmpty()) {
			return "";
		}

		StringBuilder csv = new StringBuilder();

		// Extrair todas as chaves (headers) do primeiro objeto
		// Usar LinkedHashSet para manter ordem e evitar duplicatas
		Set<String> headers = new LinkedHashSet<>(metrics.get(0).keySet());

		// Cabeçalho CSV
		csv.append(String.join(",", headers)).append("\n");

		// Dados
		for (Map<String, Object> metric : metrics) {
			List<String> values = new ArrayList<>();
			for (String header : headers) {
				Object value = metric.get(header);
				String strValue = value != null ? value.toString() : "";
				// Escapar aspas e envolver em aspas se contém vírgula, quebra de linha ou aspas
				if (strValue.contains(",") || strValue.contains("\"") || strValue.contains("\n")) {
					strValue = "\"" + strValue.replace("\"", "\"\"") + "\"";
				}
				values.add(strValue);
			}
			csv.append(String.join(",", values)).append("\n");
		}

		return csv.toString();
	}

	/**
	 * Formata tamanho de arquivo em formato legível (KB, MB, GB).
	 */
	private String formatFileSize(long bytes) {
		if (bytes < 1024) {
			return bytes + " B";
		} else if (bytes < 1024 * 1024) {
			return String.format("%.1f KB", bytes / 1024.0);
		} else if (bytes < 1024 * 1024 * 1024) {
			return String.format("%.1f MB", bytes / (1024.0 * 1024));
		} else {
			return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
		}
	}
}
