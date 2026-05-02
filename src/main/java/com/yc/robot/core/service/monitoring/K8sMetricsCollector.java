package com.yc.robot.core.service.monitoring;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.core.domain.monitoring.DeploymentMetrics;
import com.yc.robot.core.domain.monitoring.HpaMetrics;
import com.yc.robot.core.domain.monitoring.PodMetrics;

import lombok.extern.slf4j.Slf4j;

/**
 * Collector de métricas do cluster Kubernetes via kubectl.
 *
 * Executa comandos kubectl e parseia JSON para extrair:
 * - Estado dos pods (get pods -o json)
 * - Métricas de CPU/memória (top pods)
 * - Estado do HPA (get hpa -o json)
 */
@Slf4j
@Component
public class K8sMetricsCollector {

	@Value("${robot.cluster-monitoring.kubectl-path:/home/julio/bin/kubectl}")
	private String kubectlPath;

	@Value("${robot.cluster-monitoring.namespace:ecom-platform}")
	private String namespace;

	private final ObjectMapper objectMapper = new ObjectMapper();

	/**
	 * Coleta métricas agregadas por deployment.
	 *
	 * Executa kubectl get pods e kubectl get hpa, agregando dados por deployment.
	 *
	 * @param deploymentNames Lista de nomes de deployments a monitorar
	 * @return Map com métricas por deployment
	 */
	public Map<String, DeploymentMetrics> collectDeploymentMetrics(List<String> deploymentNames) {
		Map<String, DeploymentMetrics> metrics = new HashMap<>();

		try {
			// 1. Obter pods (get pods -o json)
			Map<String, List<JsonNode>> podsByDeployment = getPodsByDeployment();

			// 2. Obter top pods (CPU/memória)
			Map<String, PodResourceUsage> topPods = getTopPods();

			// 3. Obter HPAs
			Map<String, HpaMetrics> hpaMetrics = getHpaMetrics();

			// 4. Agregar por deployment
			for (String deploymentName : deploymentNames) {
				List<JsonNode> pods = podsByDeployment.getOrDefault(deploymentName, new ArrayList<>());

				if (pods.isEmpty()) {
					log.debug("Nenhum pod encontrado para deployment: {}", deploymentName);
					continue;
				}

				int readyPods = 0;
				int totalRestarts = 0;
				List<String> cpuUsages = new ArrayList<>();
				List<String> memUsages = new ArrayList<>();

				for (JsonNode pod : pods) {
					String podName = pod.path("metadata").path("name").asText();

					// READY status
					JsonNode conditions = pod.path("status").path("conditions");
					for (JsonNode condition : conditions) {
						if ("Ready".equals(condition.path("type").asText())
								&& "True".equals(condition.path("status").asText())) {
							readyPods++;
							break;
						}
					}

					// Restarts
					JsonNode containerStatuses = pod.path("status").path("containerStatuses");
					for (JsonNode container : containerStatuses) {
						totalRestarts += container.path("restartCount").asInt(0);
					}

					// CPU/Memory do top
					PodResourceUsage usage = topPods.get(podName);
					if (usage != null) {
						cpuUsages.add(usage.cpu);
						memUsages.add(usage.memory);
					}
				}

				// Calcular médias
				String avgCpu = calculateAvgCpu(cpuUsages);
				String avgMem = calculateAvgMemory(memUsages);

				// HPA do deployment (nome do HPA = service-name-hpa, não deployment-name-hpa)
				String serviceName = extractServiceName(deploymentName);
				HpaMetrics hpa = hpaMetrics.get(serviceName + "-hpa");

				// Extrair porcentagens de uso do HPA (se disponível)
				String cpuPercent = hpa != null ? hpa.getCurrentCPU() : null;
				String memoryPercent = extractMemoryPercentFromHpa(hpa);

				DeploymentMetrics depMetrics = DeploymentMetrics.builder()
						.deploymentName(deploymentName)
						.currentReplicas(pods.size())
						.desiredReplicas(hpa != null ? hpa.getDesiredReplicas() : pods.size())
						.readyPods(readyPods)
						.totalPods(pods.size())
						.restarts(totalRestarts)
						.avgCpuUsage(avgCpu)
						.avgMemoryUsage(avgMem)
						.cpuUsagePercent(cpuPercent)
						.memoryUsagePercent(memoryPercent)
						.hpa(hpa)
						.build();

				metrics.put(extractServiceName(deploymentName), depMetrics);
			}

		} catch (Exception e) {
			log.error("Erro ao coletar métricas de deployment: {}", e.getMessage(), e);
		}

		return metrics;
	}

	/**
	 * Coleta métricas individuais de pods.
	 *
	 * @param deploymentNames Lista de nomes de deployments
	 * @return Map com lista de PodMetrics por deployment
	 */
	public Map<String, List<PodMetrics>> collectPodMetrics(List<String> deploymentNames) {
		Map<String, List<PodMetrics>> metrics = new HashMap<>();

		try {
			Map<String, List<JsonNode>> podsByDeployment = getPodsByDeployment();
			Map<String, PodResourceUsage> topPods = getTopPods();

			for (String deploymentName : deploymentNames) {
				List<JsonNode> pods = podsByDeployment.getOrDefault(deploymentName, new ArrayList<>());
				List<PodMetrics> podMetricsList = new ArrayList<>();

				for (JsonNode pod : pods) {
					String podName = pod.path("metadata").path("name").asText();
					String status = pod.path("status").path("phase").asText();
					String nodeName = pod.path("spec").path("nodeName").asText();
					String creationTime = pod.path("metadata").path("creationTimestamp").asText();

					int restartCount = 0;
					JsonNode containerStatuses = pod.path("status").path("containerStatuses");
					for (JsonNode container : containerStatuses) {
						restartCount += container.path("restartCount").asInt(0);
					}

					PodResourceUsage usage = topPods.get(podName);
					String cpuUsage = usage != null ? usage.cpu : "N/A";
					String memUsage = usage != null ? usage.memory : "N/A";

					String age = calculateAge(creationTime);

					PodMetrics podMetrics = PodMetrics.builder()
							.podName(podName)
							.status(status)
							.cpuUsage(cpuUsage)
							.memoryUsage(memUsage)
							.restartCount(restartCount)
							.age(age)
							.nodeName(nodeName)
							.build();

					podMetricsList.add(podMetrics);
				}

				metrics.put(extractServiceName(deploymentName), podMetricsList);
			}

		} catch (Exception e) {
			log.error("Erro ao coletar métricas de pods: {}", e.getMessage(), e);
		}

		return metrics;
	}

	/**
	 * Executa kubectl get pods -o json e agrupa por deployment.
	 */
	private Map<String, List<JsonNode>> getPodsByDeployment() throws Exception {
		String command = String.format("%s get pods -n %s -o json", kubectlPath, namespace);
		String json = executeCommand(command);

		JsonNode root = objectMapper.readTree(json);
		JsonNode items = root.path("items");

		Map<String, List<JsonNode>> podsByDeployment = new HashMap<>();

		for (JsonNode pod : items) {
			String podName = pod.path("metadata").path("name").asText();

			// Extrair deployment name do pod name (formato: deployment-hash-randomid)
			String deploymentName = extractDeploymentName(podName);

			podsByDeployment
					.computeIfAbsent(deploymentName, k -> new ArrayList<>())
					.add(pod);
		}

		return podsByDeployment;
	}

	/**
	 * Executa kubectl top pods e retorna CPU/memória por pod.
	 */
	private Map<String, PodResourceUsage> getTopPods() {
		Map<String, PodResourceUsage> topPods = new HashMap<>();

		try {
			String command = String.format("%s top pods -n %s --no-headers", kubectlPath, namespace);
			String output = executeCommand(command);

			// Formato: POD_NAME   CPU(cores)   MEMORY(bytes)
			for (String line : output.split("\n")) {
				String[] parts = line.trim().split("\\s+");
				if (parts.length >= 3) {
					String podName = parts[0];
					String cpu = parts[1];
					String memory = parts[2];
					topPods.put(podName, new PodResourceUsage(cpu, memory));
				}
			}
		} catch (Exception e) {
			log.warn("Erro ao obter top pods (pode ser normal se metrics-server não instalado): {}", e.getMessage());
		}

		return topPods;
	}

	/**
	 * Executa kubectl get hpa -o json e retorna métricas por HPA.
	 */
	private Map<String, HpaMetrics> getHpaMetrics() {
		Map<String, HpaMetrics> hpaMetrics = new HashMap<>();

		try {
			String command = String.format("%s get hpa -n %s -o json", kubectlPath, namespace);
			String json = executeCommand(command);

			JsonNode root = objectMapper.readTree(json);
			JsonNode items = root.path("items");

			for (JsonNode hpa : items) {
				String hpaName = hpa.path("metadata").path("name").asText();

				int currentReplicas = hpa.path("status").path("currentReplicas").asInt(0);
				int desiredReplicas = hpa.path("status").path("desiredReplicas").asInt(0);
				int minPods = hpa.path("spec").path("minReplicas").asInt(1);
				int maxPods = hpa.path("spec").path("maxReplicas").asInt(1);

				// Current CPU (pode estar em currentMetrics)
				String currentCPU = "N/A";
				JsonNode currentMetrics = hpa.path("status").path("currentMetrics");
				for (JsonNode metric : currentMetrics) {
					if ("Resource".equals(metric.path("type").asText())
							&& "cpu".equals(metric.path("resource").path("name").asText())) {
						currentCPU = metric.path("resource").path("current").path("averageUtilization").asText() + "%";
						break;
					}
				}

				// Target CPU (spec.metrics)
				String targetCPU = "N/A";
				JsonNode specMetrics = hpa.path("spec").path("metrics");
				for (JsonNode metric : specMetrics) {
					if ("Resource".equals(metric.path("type").asText())
							&& "cpu".equals(metric.path("resource").path("name").asText())) {
						targetCPU = metric.path("resource").path("target").path("averageUtilization").asText() + "%";
						break;
					}
				}

				HpaMetrics metrics = HpaMetrics.builder()
						.hpaName(hpaName)
						.currentReplicas(currentReplicas)
						.desiredReplicas(desiredReplicas)
						.currentCPU(currentCPU)
						.targetCPU(targetCPU)
						.minPods(minPods)
						.maxPods(maxPods)
						.build();

				hpaMetrics.put(hpaName, metrics);
			}

		} catch (Exception e) {
			log.error("Erro ao obter HPAs: {}", e.getMessage(), e);
		}

		return hpaMetrics;
	}

	/**
	 * Executa comando shell e retorna output.
	 */
	private String executeCommand(String command) throws Exception {
		ProcessBuilder pb = new ProcessBuilder("sh", "-c", command);
		Process process = pb.start();

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
			String output = reader.lines().collect(Collectors.joining("\n"));
			int exitCode = process.waitFor();

			if (exitCode != 0) {
				try (BufferedReader errorReader = new BufferedReader(
						new InputStreamReader(process.getErrorStream()))) {
					String error = errorReader.lines().collect(Collectors.joining("\n"));
					throw new RuntimeException(
							String.format("Comando falhou (exit=%d): %s\nErro: %s", exitCode, command, error));
				}
			}

			return output;
		}
	}

	/**
	 * Extrai deployment name do pod name.
	 *
	 * Exemplo: "ecom-atendimento-deployment-5f46559cfb-52cfv" → "ecom-atendimento-deployment"
	 */
	private String extractDeploymentName(String podName) {
		// Remove hash e random ID (últimos 2 segmentos separados por -)
		String[] parts = podName.split("-");
		if (parts.length >= 3) {
			// Remover últimos 2 segmentos
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < parts.length - 2; i++) {
				if (i > 0)
					sb.append("-");
				sb.append(parts[i]);
			}
			return sb.toString();
		}
		return podName;
	}

	/**
	 * Extrai nome do serviço do deployment name.
	 *
	 * Exemplo: "ecom-atendimento-deployment" → "ecom-atendimento"
	 */
	private String extractServiceName(String deploymentName) {
		return deploymentName.replace("-deployment", "");
	}

	/**
	 * Calcula CPU médio de uma lista de valores.
	 *
	 * Formato: "75m" → millicores
	 */
	private String calculateAvgCpu(List<String> cpuUsages) {
		if (cpuUsages.isEmpty())
			return "N/A";

		try {
			long totalMillicores = 0;
			for (String cpu : cpuUsages) {
				// Remover 'm' e converter para long
				String value = cpu.replace("m", "");
				totalMillicores += Long.parseLong(value);
			}
			long avgMillicores = totalMillicores / cpuUsages.size();
			return avgMillicores + "m";
		} catch (Exception e) {
			return "N/A";
		}
	}

	/**
	 * Calcula memória média de uma lista de valores.
	 *
	 * Formato: "512Mi" → mebibytes
	 */
	private String calculateAvgMemory(List<String> memUsages) {
		if (memUsages.isEmpty())
			return "N/A";

		try {
			long totalMi = 0;
			for (String mem : memUsages) {
				// Remover 'Mi' e converter para long
				String value = mem.replace("Mi", "");
				totalMi += Long.parseLong(value);
			}
			long avgMi = totalMi / memUsages.size();
			return avgMi + "Mi";
		} catch (Exception e) {
			return "N/A";
		}
	}

	/**
	 * Calcula idade do pod a partir do timestamp de criação.
	 */
	private String calculateAge(String creationTimestamp) {
		try {
			// Formato ISO: 2026-03-22T17:45:30Z
			java.time.Instant creation = java.time.Instant.parse(creationTimestamp);
			java.time.Instant now = java.time.Instant.now();
			long seconds = java.time.Duration.between(creation, now).getSeconds();

			if (seconds < 60) {
				return seconds + "s";
			} else if (seconds < 3600) {
				return (seconds / 60) + "m" + (seconds % 60) + "s";
			} else {
				long hours = seconds / 3600;
				long mins = (seconds % 3600) / 60;
				return hours + "h" + mins + "m";
			}
		} catch (Exception e) {
			return "N/A";
		}
	}

	/**
	 * Extrai porcentagem de memória do HPA (se disponível).
	 */
	private String extractMemoryPercentFromHpa(HpaMetrics hpa) {
		if (hpa == null) {
			return null;
		}

		// O HPA pode ter métricas de memória em currentMetrics
		// Por enquanto, retorna null (memória não é comumente usada no HPA)
		// TODO: Implementar se necessário extraindo de currentMetrics
		return null;
	}

	/**
	 * Classe auxiliar para armazenar CPU/memória de um pod.
	 */
	private static class PodResourceUsage {
		String cpu;
		String memory;

		PodResourceUsage(String cpu, String memory) {
			this.cpu = cpu;
			this.memory = memory;
		}
	}
}
