package com.yc.robot.core.domain.monitoring;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Métricas de um HorizontalPodAutoscaler (HPA) Kubernetes.
 *
 * Captura o estado de autoscaling de um deployment.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class HpaMetrics {

	/**
	 * Nome do HPA (ex: "ecom-atendimento-hpa").
	 */
	private String hpaName;

	/**
	 * Número atual de réplicas.
	 */
	private Integer currentReplicas;

	/**
	 * Número desejado de réplicas (calculado pelo HPA baseado em métricas).
	 */
	private Integer desiredReplicas;

	/**
	 * Uso atual de CPU (ex: "77%").
	 */
	private String currentCPU;

	/**
	 * Target de CPU configurado no HPA (ex: "70%").
	 */
	private String targetCPU;

	/**
	 * Número mínimo de pods (minReplicas).
	 */
	private Integer minPods;

	/**
	 * Número máximo de pods (maxReplicas).
	 */
	private Integer maxPods;
}
