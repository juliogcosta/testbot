package com.yc.robot.adapter.outbound.projection;

import java.util.List;
import java.util.Map;

import com.yc.robot.core.domain.client.ProjectionState;

/**
 * Interface para clientes de consulta de projeções (read model).
 *
 * Implementações:
 * - PersistenceQProjectionClient: Cliente genérico para persistence-q (qualquer entidade)
 * - EcomAtendimentoProjectionClient: Cliente específico para ecom.atendimento.projection (apenas atendimento)
 *
 * Padrão Strategy para permitir múltiplas implementações e seleção via factory.
 */
public interface ProjectionClient {

	/**
	 * Consulta projeção por aggregateId.
	 *
	 * @param entityName Nome da entidade (ex: "atendimento", "pedido")
	 * @param aggregateId UUID do agregado
	 * @param tenantId Tenant ID
	 * @return Estado normalizado da projeção (ou null se não encontrado)
	 */
	ProjectionState queryByAggregateId(
			String entityName,
			String aggregateId,
			String tenantId);

	/**
	 * Consulta projeções com filtros genéricos.
	 *
	 * @param entityName Nome da entidade
	 * @param filters Filtros (ex: {"id": 1}, {"status": "ATIVO"})
	 * @param tenantId Tenant ID
	 * @param limit Limite de resultados (null = sem limite)
	 * @return Lista de projeções encontradas
	 */
	List<ProjectionState> query(
			String entityName,
			Map<String, Object> filters,
			String tenantId,
			Integer limit);

	/**
	 * Consulta todas as projeções disponíveis (com limite).
	 *
	 * @param entityName Nome da entidade
	 * @param tenantId Tenant ID
	 * @param limit Limite de resultados
	 * @return Lista de projeções
	 */
	List<ProjectionState> queryAll(String entityName, String tenantId, int limit);

	/**
	 * Busca projeção por ID (entidade convencional com id numérico).
	 *
	 * @param entityName Nome da entidade
	 * @param id ID da entidade (Long)
	 * @param tenantId Tenant ID
	 * @return Estado da projeção
	 * @throws IllegalStateException se não encontrada
	 */
	ProjectionState queryById(String entityName, Long id, String tenantId);

	/**
	 * Verifica se este client suporta a entidade especificada.
	 *
	 * @param entityName Nome da entidade
	 * @return true se suporta, false caso contrário
	 */
	boolean supports(String entityName);

	/**
	 * Retorna URL base do serviço (para logs/debug).
	 */
	String getBaseUrl();
}
