package com.yc.robot.core.domain.monitoring;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Métricas agregadas de um deployment Kubernetes.
 *
 * Representa o estado geral de um microservice (todos os pods).
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DeploymentMetrics {

	/**
	 * Nome do deployment (ex: "ecom-atendimento-deployment").
	 */
	private String deploymentName;

	/**
	 * Número atual de réplicas.
	 */
	private Integer currentReplicas;

	/**
	 * Número desejado de réplicas (pode diferir se HPA está escalando).
	 */
	private Integer desiredReplicas;

	/**
	 * Número de pods prontos (READY 1/1).
	 */
	private Integer readyPods;

	/**
	 * Número total de pods (incluindo não-prontos).
	 */
	private Integer totalPods;

	/**
	 * Soma total de restarts de todos os pods.
	 */
	private Integer restarts;

	/**
	 * Uso médio de CPU (agregado de todos os pods).
	 *
	 * Formato: "450m" (millicores)
	 */
	private String avgCpuUsage;

	/**
	 * Uso médio de memória (agregado de todos os pods).
	 *
	 * Formato: "512Mi" ou "1024Mi"
	 */
	private String avgMemoryUsage;

	/**
	 * Taxa de uso de CPU em porcentagem (do HPA).
	 *
	 * Formato: "45%" ou null se HPA não disponível
	 */
	private String cpuUsagePercent;

	/**
	 * Taxa de uso de memória em porcentagem (do HPA).
	 *
	 * Formato: "60%" ou null se HPA não disponível
	 */
	private String memoryUsagePercent;

	/**
	 * Métricas do HPA associado (se existir).
	 */
	private HpaMetrics hpa;
}
