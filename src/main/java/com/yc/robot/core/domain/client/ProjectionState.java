package com.yc.robot.core.domain.client;

import java.util.Map;

import lombok.Builder;
import lombok.Data;

/**
 * Estado normalizado de uma projeção (read model).
 *
 * Abstrai diferenças estruturais entre implementações de ProjectionClient.
 * Exemplos:
 * - PersistenceQ: {"aggregateid": "uuid", "status": "CONFIRMADO", ...}
 * - EcomAtendimentoProjection: {"aggregateId": "uuid", "status": "CONFIRMADO", "cliente": "{\"id\":1,...}", ...}
 */
@Data
@Builder
public class ProjectionState {

	/**
	 * UUID do agregado.
	 */
	private String aggregateId;

	/**
	 * Status/estado atual da projeção.
	 */
	private String status;

	/**
	 * Dados completos da projeção (estrutura original transformada se necessário).
	 *
	 * IMPORTANTE:
	 * - Para PersistenceQ: dados diretos do banco
	 * - Para EcomAtendimentoProjection: campos JSON strings são parseados para Map
	 */
	private Map<String, Object> rawData;
}
