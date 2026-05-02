package com.yc.robot.core.service.monitoring;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.yc.robot.core.domain.monitoring.ClusterSnapshot;
import com.yc.robot.core.domain.monitoring.DeploymentMetrics;
import com.yc.robot.core.domain.monitoring.PodMetrics;

import lombok.extern.slf4j.Slf4j;

/**
 * Serviço de exportação de snapshots de cluster para CSV.
 *
 * Exporta 3 arquivos CSV ao fim da execução de uma timeline:
 * 1. {timelineId}_deployment-metrics.csv - Métricas agregadas por deployment
 * 2. {timelineId}_pod-metrics.csv - Métricas individuais de pods
 * 3. {timelineId}_request-rate.csv - Taxa de requisições ao longo do tempo
 */
@Slf4j
@Service("clusterCsvExportService")
public class CsvExportService {

	@Value("${robot.cluster-monitoring.export-dir:/mnt/logs}")
	private String exportDir;

	private static final DateTimeFormatter TIMESTAMP_FORMATTER =
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

	/**
	 * Exporta todos os snapshots de uma timeline para arquivos CSV.
	 *
	 * @param timelineId ID da timeline
	 * @param snapshots Lista de snapshots coletados
	 */
	public void exportSnapshots(String timelineId, List<ClusterSnapshot> snapshots) {
		if (snapshots == null || snapshots.isEmpty()) {
			log.warn("Nenhum snapshot para exportar: timelineId={}", timelineId);
			return;
		}

		try {
			// Criar diretório de exportação se não existir
			Path exportPath = Paths.get(exportDir);
			if (!Files.exists(exportPath)) {
				Files.createDirectories(exportPath);
			}

			// Exportar 3 arquivos CSV
			exportDeploymentMetrics(timelineId, snapshots);
			exportPodMetrics(timelineId, snapshots);
			exportRequestRate(timelineId, snapshots);

			log.info("Exportação CSV concluída: timelineId={}, total snapshots={}, diretório={}",
					timelineId, snapshots.size(), exportDir);

		} catch (Exception e) {
			log.error("Erro ao exportar snapshots para CSV: timelineId={}, erro={}",
					timelineId, e.getMessage(), e);
		}
	}

	/**
	 * Exporta métricas de deployments para CSV.
	 *
	 * Formato: timestamp,phaseIndex,phaseName,deployment,currentReplicas,desiredReplicas,
	 *          readyPods,totalPods,restarts,avgCpuUsage,cpuUsagePercent,avgMemoryUsage,memoryUsagePercent
	 */
	private void exportDeploymentMetrics(String timelineId, List<ClusterSnapshot> snapshots) throws IOException {
		String filename = String.format("%s_deployment-metrics.csv", timelineId);
		Path filePath = Paths.get(exportDir, filename);

		try (BufferedWriter writer = Files.newBufferedWriter(filePath)) {
			// Header
			writer.write("timestamp,phaseIndex,phaseName,deployment,currentReplicas,desiredReplicas," +
					"readyPods,totalPods,restarts,avgCpuUsage,cpuUsagePercent,avgMemoryUsage,memoryUsagePercent," +
					"hpaCurrentReplicas,hpaDesiredReplicas,hpaCurrentCPU,hpaTargetCPU,hpaMinPods,hpaMaxPods\n");

			// Data rows
			for (ClusterSnapshot snapshot : snapshots) {
				String timestamp = TIMESTAMP_FORMATTER.format(snapshot.getTimestamp());
				Integer phaseIndex = snapshot.getPhaseIndex();
				String phaseName = snapshot.getPhaseName() != null ? snapshot.getPhaseName() : "";

				Map<String, DeploymentMetrics> deployments = snapshot.getDeploymentMetrics();
				if (deployments != null) {
					for (Map.Entry<String, DeploymentMetrics> entry : deployments.entrySet()) {
						String deploymentName = entry.getKey();
						DeploymentMetrics metrics = entry.getValue();

						writer.write(String.format("%s,%s,%s,%s,%d,%d,%d,%d,%d,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s\n",
								timestamp,
								phaseIndex != null ? phaseIndex : "",
								escapeCsv(phaseName),
								deploymentName,
								metrics.getCurrentReplicas(),
								metrics.getDesiredReplicas(),
								metrics.getReadyPods(),
								metrics.getTotalPods(),
								metrics.getRestarts(),
								metrics.getAvgCpuUsage() != null ? metrics.getAvgCpuUsage() : "",
								metrics.getCpuUsagePercent() != null ? metrics.getCpuUsagePercent() : "",
								metrics.getAvgMemoryUsage() != null ? metrics.getAvgMemoryUsage() : "",
								metrics.getMemoryUsagePercent() != null ? metrics.getMemoryUsagePercent() : "",
								metrics.getHpa() != null ? metrics.getHpa().getCurrentReplicas() : "",
								metrics.getHpa() != null ? metrics.getHpa().getDesiredReplicas() : "",
								metrics.getHpa() != null ? metrics.getHpa().getCurrentCPU() : "",
								metrics.getHpa() != null ? metrics.getHpa().getTargetCPU() : "",
								metrics.getHpa() != null ? metrics.getHpa().getMinPods() : "",
								metrics.getHpa() != null ? metrics.getHpa().getMaxPods() : ""
						));
					}
				}
			}
		}

		log.info("Exportado: {}", filePath);
	}

	/**
	 * Exporta métricas de pods para CSV.
	 *
	 * Formato: timestamp,phaseIndex,phaseName,deployment,podName,status,cpuUsage,memoryUsage,restartCount,age,nodeName
	 */
	private void exportPodMetrics(String timelineId, List<ClusterSnapshot> snapshots) throws IOException {
		String filename = String.format("%s_pod-metrics.csv", timelineId);
		Path filePath = Paths.get(exportDir, filename);

		try (BufferedWriter writer = Files.newBufferedWriter(filePath)) {
			// Header
			writer.write("timestamp,phaseIndex,phaseName,deployment,podName,status,cpuUsage,memoryUsage,restartCount,age,nodeName\n");

			// Data rows
			for (ClusterSnapshot snapshot : snapshots) {
				String timestamp = TIMESTAMP_FORMATTER.format(snapshot.getTimestamp());
				Integer phaseIndex = snapshot.getPhaseIndex();
				String phaseName = snapshot.getPhaseName() != null ? snapshot.getPhaseName() : "";

				Map<String, List<PodMetrics>> podsByDeployment = snapshot.getPodMetrics();
				if (podsByDeployment != null) {
					for (Map.Entry<String, List<PodMetrics>> entry : podsByDeployment.entrySet()) {
						String deploymentName = entry.getKey();
						List<PodMetrics> pods = entry.getValue();

						for (PodMetrics pod : pods) {
							writer.write(String.format("%s,%s,%s,%s,%s,%s,%s,%s,%d,%s,%s\n",
									timestamp,
									phaseIndex != null ? phaseIndex : "",
									escapeCsv(phaseName),
									deploymentName,
									pod.getPodName(),
									pod.getStatus() != null ? pod.getStatus() : "",
									pod.getCpuUsage() != null ? pod.getCpuUsage() : "",
									pod.getMemoryUsage() != null ? pod.getMemoryUsage() : "",
									pod.getRestartCount(),
									pod.getAge() != null ? pod.getAge() : "",
									pod.getNodeName() != null ? pod.getNodeName() : ""
							));
						}
					}
				}
			}
		}

		log.info("Exportado: {}", filePath);
	}

	/**
	 * Exporta taxa de requisições para CSV.
	 *
	 * Formato: timestamp,phaseIndex,phaseName,plannedRequestsPerMinute,actualRequestsPerMinute,
	 *          totalRequestsInSnapshot,requestsByEndpoint (endpoint1:count1;endpoint2:count2;...)
	 */
	private void exportRequestRate(String timelineId, List<ClusterSnapshot> snapshots) throws IOException {
		String filename = String.format("%s_request-rate.csv", timelineId);
		Path filePath = Paths.get(exportDir, filename);

		try (BufferedWriter writer = Files.newBufferedWriter(filePath)) {
			// Header
			writer.write("timestamp,phaseIndex,phaseName,plannedRequestsPerMinute,actualRequestsPerMinute,totalRequestsInSnapshot,requestsByEndpoint\n");

			// Data rows
			for (ClusterSnapshot snapshot : snapshots) {
				String timestamp = TIMESTAMP_FORMATTER.format(snapshot.getTimestamp());
				Integer phaseIndex = snapshot.getPhaseIndex();
				String phaseName = snapshot.getPhaseName() != null ? snapshot.getPhaseName() : "";

				if (snapshot.getRequestRate() != null) {
					var rate = snapshot.getRequestRate();

					// Calcular total de requisições no snapshot (soma do requestsByEndpoint)
					int totalInSnapshot = 0;
					if (rate.getRequestsByEndpoint() != null) {
						totalInSnapshot = rate.getRequestsByEndpoint().values().stream()
								.mapToInt(Integer::intValue)
								.sum();
					}

					// Formatar requestsByEndpoint como "endpoint1:count1;endpoint2:count2"
					StringBuilder endpoints = new StringBuilder();
					if (rate.getRequestsByEndpoint() != null && !rate.getRequestsByEndpoint().isEmpty()) {
						rate.getRequestsByEndpoint().forEach((endpoint, count) -> {
							if (endpoints.length() > 0) {
								endpoints.append(";");
							}
							endpoints.append(endpoint).append(":").append(count);
						});
					}

					writer.write(String.format("%s,%s,%s,%.2f,%.2f,%d,%s\n",
							timestamp,
							phaseIndex != null ? phaseIndex : "",
							escapeCsv(phaseName),
							rate.getPlannedRequestsPerMinute() != null ? rate.getPlannedRequestsPerMinute() : 0.0,
							rate.getActualRequestsPerMinute() != null ? rate.getActualRequestsPerMinute() : 0.0,
							totalInSnapshot,
							escapeCsv(endpoints.toString())
					));
				}
			}
		}

		log.info("Exportado: {}", filePath);
	}

	/**
	 * Escapa string para CSV (adiciona aspas se contém vírgula ou quebra de linha).
	 */
	private String escapeCsv(String value) {
		if (value == null) {
			return "";
		}
		if (value.contains(",") || value.contains("\n") || value.contains("\"")) {
			return "\"" + value.replace("\"", "\"\"") + "\"";
		}
		return value;
	}
}
