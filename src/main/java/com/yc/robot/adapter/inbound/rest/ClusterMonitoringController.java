package com.yc.robot.adapter.inbound.rest;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.core.domain.monitoring.ClusterSnapshot;
import com.yc.robot.core.service.ClusterMonitoringService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * REST API para consulta de métricas de monitoramento de cluster.
 *
 * Endpoints:
 * - GET /{timelineId} → Todos os snapshots
 * - GET /{timelineId}/current → Snapshot mais recente
 * - GET /{timelineId}/phase/{phaseIndex} → Snapshots de uma fase específica
 */
@Slf4j
@RestController
@RequestMapping("/monitoring/cluster")
@ConditionalOnProperty(name = "robot.cluster-monitoring.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class ClusterMonitoringController {

	private final ClusterMonitoringService monitoringService;

	/**
	 * Obtém todos os snapshots de uma timeline.
	 *
	 * GET /monitoring/cluster/{timelineId}
	 *
	 * @param timelineId ID da timeline
	 * @return Lista de snapshots ordenados por measurementSequence
	 */
	@GetMapping("/{timelineId}")
	public ResponseEntity<List<ClusterSnapshot>> getAllSnapshots(@PathVariable String timelineId) {
		log.debug("Consultando snapshots: timelineId={}", timelineId);

		List<ClusterSnapshot> snapshots = monitoringService.getSnapshots(timelineId);

		return ResponseEntity.ok(snapshots);
	}

	/**
	 * Obtém o snapshot mais recente de uma timeline.
	 *
	 * GET /monitoring/cluster/{timelineId}/current
	 *
	 * @param timelineId ID da timeline
	 * @return Snapshot mais recente ou 404 se não encontrado
	 */
	@GetMapping("/{timelineId}/current")
	public ResponseEntity<ClusterSnapshot> getCurrentSnapshot(@PathVariable String timelineId) {
		log.debug("Consultando snapshot atual: timelineId={}", timelineId);

		ClusterSnapshot snapshot = monitoringService.getLatestSnapshot(timelineId);

		if (snapshot == null) {
			return ResponseEntity.notFound().build();
		}

		return ResponseEntity.ok(snapshot);
	}

	/**
	 * Obtém snapshots de uma fase específica.
	 *
	 * GET /monitoring/cluster/{timelineId}/phase/{phaseIndex}
	 *
	 * @param timelineId ID da timeline
	 * @param phaseIndex Índice da fase (0-based)
	 * @return Lista de snapshots da fase
	 */
	@GetMapping("/{timelineId}/phase/{phaseIndex}")
	public ResponseEntity<List<ClusterSnapshot>> getPhaseSnapshots(
			@PathVariable String timelineId,
			@PathVariable int phaseIndex) {

		log.debug("Consultando snapshots da fase: timelineId={}, phaseIndex={}", timelineId, phaseIndex);

		List<ClusterSnapshot> snapshots = monitoringService.getSnapshotsByPhase(timelineId, phaseIndex);

		return ResponseEntity.ok(snapshots);
	}
}
