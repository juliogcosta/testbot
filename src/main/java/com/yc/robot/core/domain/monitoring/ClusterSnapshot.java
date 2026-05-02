package com.yc.robot.core.domain.monitoring;

import java.time.Instant;
import java.util.Map;

import com.yc.robot.core.domain.timeline.PhaseStatus;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Snapshot do estado do cluster Kubernetes em um momento específico.
 *
 * Captura métricas agregadas por deployment e métricas individuais por pod,
 * correlacionando com a fase da timeline em execução.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ClusterSnapshot {

	/**
	 * ID único do snapshot.
	 */
	private String snapshotId;

	/**
	 * ID da timeline associada.
	 */
	private String timelineId;

	/**
	 * Índice da fase atual (0-based).
	 */
	private Integer phaseIndex;

	/**
	 * Nome da fase atual.
	 */
	private String phaseName;

	/**
	 * Status da fase atual no momento do snapshot.
	 */
	private PhaseStatus phaseStatus;

	/**
	 * Timestamp do snapshot (quando foi coletado).
	 */
	private Instant timestamp;

	/**
	 * Número sequencial da medição (1, 2, 3, ...).
	 */
	private Long measurementSequence;

	/**
	 * Métricas agregadas por deployment.
	 *
	 * Key: nome do microservice (ex: "ecom-atendimento")
	 * Value: métricas agregadas do deployment
	 */
	private Map<String, DeploymentMetrics> deploymentMetrics;

	/**
	 * Métricas individuais por pod.
	 *
	 * Key: nome do deployment (ex: "ecom-atendimento")
	 * Value: lista de métricas de cada pod do deployment
	 */
	private Map<String, java.util.List<PodMetrics>> podMetrics;

	/**
	 * Snapshot da taxa de requisições (planejada vs real).
	 */
	private RequestRateSnapshot requestRate;
}
