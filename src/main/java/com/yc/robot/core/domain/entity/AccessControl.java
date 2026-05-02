package com.yc.robot.core.domain.entity;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Representa controle de acesso de uma entidade.
 *
 * Define quais roles têm permissão de leitura e escrita.
 *
 * Estrutura JSON (dentro de _conf.accessControl):
 * {
 *   "read": ["MASTER", "ATENDENTE", "GERENTE"],
 *   "write": ["MASTER", "GERENTE"]
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AccessControl {

	/**
	 * Roles com permissão de leitura.
	 */
	private List<String> read;

	/**
	 * Roles com permissão de escrita (CREATE, UPDATE, DELETE).
	 */
	private List<String> write;
}
