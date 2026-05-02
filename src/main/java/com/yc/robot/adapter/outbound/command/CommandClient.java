package com.yc.robot.adapter.outbound.command;

import com.yc.robot.core.domain.client.AggregateState;
import com.yc.robot.core.domain.client.CommandResponse;

/**
 * Interface para clientes de execução de comandos CQRS (write model).
 *
 * Implementações:
 * - PersistenceCrsCommandClient: Cliente genérico para persistence-crs (qualquer BC/agregado)
 * - EcomAtendimentoCommandClient: Cliente específico para ecom.atendimento (assistencia.atendimento)
 *
 * Padrão Strategy para permitir múltiplas implementações e seleção via factory.
 */
public interface CommandClient {

	/**
	 * Executa comando CQRS no write model.
	 *
	 * @param boundedContext Bounded context (ex: "assistencia", "vendas")
	 * @param aggregateName Nome do agregado (ex: "atendimento", "pedido")
	 * @param commandName Nome do comando (ex: "solicitar", "ajustar")
	 * @param payloadJson Payload JSON completo do comando (pode incluir wrapper ou não, dependendo da implementação)
	 * @param tenantId Tenant ID
	 * @return Resposta normalizada contendo aggregateId
	 * @throws IllegalStateException se comando falhar
	 */
	CommandResponse executeCommand(
			String boundedContext,
			String aggregateName,
			String commandName,
			String payloadJson,
			String tenantId);

	/**
	 * Consulta estado atual de um agregado no write model.
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @param aggregateId UUID do agregado
	 * @param tenantId Tenant ID
	 * @return Estado normalizado do agregado
	 * @throws IllegalStateException se agregado não encontrado ou erro na consulta
	 */
	AggregateState getAggregateById(
			String boundedContext,
			String aggregateName,
			String aggregateId,
			String tenantId);

	/**
	 * Verifica se este client suporta o bounded context e agregado especificados.
	 *
	 * @param boundedContext Bounded context
	 * @param aggregateName Nome do agregado
	 * @return true se suporta, false caso contrário
	 */
	boolean supports(String boundedContext, String aggregateName);

	/**
	 * Retorna URL base do serviço (para logs/debug).
	 */
	String getBaseUrl();

	/**
	 * Verifica se o serviço está acessível (health check).
	 */
	boolean isHealthy();
}
