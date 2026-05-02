package com.yc.robot.core.domain.monitoring;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Métricas de um pod individual Kubernetes.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class PodMetrics {

	/**
	 * Nome completo do pod (ex: "ecom-atendimento-deployment-5f46559cfb-52cfv").
	 */
	private String podName;

	/**
	 * Status do pod (Running, Pending, CrashLoopBackOff, etc.).
	 */
	private String status;

	/**
	 * Uso de CPU do pod.
	 *
	 * Formato: "77m" (millicores)
	 */
	private String cpuUsage;

	/**
	 * Uso de memória do pod.
	 *
	 * Formato: "512Mi"
	 */
	private String memoryUsage;

	/**
	 * Número de restarts do pod.
	 */
	private Integer restartCount;

	/**
	 * Idade do pod (ex: "6m48s").
	 */
	private String age;

	/**
	 * Nome do nó onde o pod está rodando.
	 */
	private String nodeName;
}
