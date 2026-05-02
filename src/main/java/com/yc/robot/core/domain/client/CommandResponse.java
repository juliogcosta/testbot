package com.yc.robot.core.domain.client;

import java.util.Map;

import lombok.Builder;
import lombok.Data;

/**
 * Resposta normalizada de execução de comando CQRS.
 *
 * Usado para abstrair diferenças entre implementações de CommandClient
 * (ex: PersistenceCrsCommandClient vs EcomAtendimentoCommandClient).
 */
@Data
@Builder
public class CommandResponse {

	/**
	 * UUID do agregado (retornado após criação ou extraído da resposta).
	 */
	private String aggregateId;

	/**
	 * Versão do agregado (se disponível na resposta).
	 */
	private Integer version;

	/**
	 * Resposta completa original (sem transformações).
	 * Útil para debug e casos especiais.
	 */
	private Map<String, Object> rawResponse;
}
