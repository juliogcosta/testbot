package com.yc.robot.core.domain.monitoring;

import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Snapshot da taxa de requisições em um momento específico.
 *
 * Compara a taxa planejada (do arquivo de timeline) com a taxa real
 * (medida das requisições saindo do exp-robot).
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class RequestRateSnapshot {

	/**
	 * Taxa de requisições planejada (requisições/minuto).
	 *
	 * Calculada a partir dos workflows planejados na fase.
	 */
	private Double plannedRequestsPerMinute;

	/**
	 * Taxa de requisições real (requisições/minuto).
	 *
	 * Medida das requisições HTTP efetivamente enviadas pelo exp-robot
	 * na janela de 1 minuto.
	 */
	private Double actualRequestsPerMinute;

	/**
	 * Requisições por endpoint.
	 *
	 * Key: endpoint (ex: "POST /api/persistence-crs/commands")
	 * Value: número de requisições no último minuto
	 */
	private Map<String, Integer> requestsByEndpoint;
}
