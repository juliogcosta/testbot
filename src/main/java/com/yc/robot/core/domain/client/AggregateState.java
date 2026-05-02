package com.yc.robot.core.domain.client;

import java.util.Map;

import lombok.Builder;
import lombok.Data;

/**
 * Estado normalizado de um agregado (write model).
 *
 * Abstrai diferenças estruturais entre implementações de CommandClient.
 * Exemplos:
 * - PersistenceCrs: {"id": "uuid", "status": "SOLICITADO", ...}
 * - EcomAtendimento: {"aggregateId": "uuid", "version": 1, "atendimento": {"id": "uuid", "status": "SOLICITADO", ...}}
 */
@Data
@Builder
public class AggregateState {

	/**
	 * UUID do agregado.
	 */
	private String aggregateId;

	/**
	 * Status/estado atual do agregado.
	 * Exemplo: "SOLICITADO", "CONFIRMADO", "FINALIZADO"
	 */
	private String status;

	/**
	 * Versão do agregado (se disponível).
	 */
	private Integer version;

	/**
	 * Dados completos do agregado (estrutura original sem transformações).
	 *
	 * IMPORTANTE: Mantém estrutura nativa de cada implementação para preservar
	 * campos aninhados e permitir reutilização em payload building.
	 */
	private Map<String, Object> rawData;
}
