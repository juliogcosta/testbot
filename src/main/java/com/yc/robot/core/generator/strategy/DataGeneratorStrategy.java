package com.yc.robot.core.generator.strategy;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

/**
 * Interface para strategies de geração de dados.
 *
 * Cada strategy é responsável por gerar valores para um tipo específico
 * (String, Long, Integer, Boolean, Date, Float, Double, Timestamp, Text, Json).
 *
 * IMPORTANTE: Todas as strategies são 100% GENÉRICAS - não há código específico de domínio.
 */
public interface DataGeneratorStrategy {

	/**
	 * Gera valor para um atributo baseado em suas especificações.
	 *
	 * @param attrSpec Especificação do atributo (tipo, length, nullable, etc.)
	 * @param context Contexto de geração (virtualId, seed, tenantId, etc.)
	 * @return Valor gerado (tipo depende da strategy)
	 */
	Object generate(AttributeSpec attrSpec, GenerationContext context);

	/**
	 * Verifica se esta strategy suporta o atributo especificado.
	 *
	 * @param attrSpec Especificação do atributo
	 * @param context Contexto de geração
	 * @return true se suporta
	 */
	boolean supports(AttributeSpec attrSpec, GenerationContext context);

	/**
	 * Retorna o tipo suportado por esta strategy.
	 *
	 * @return Nome do tipo (ex: "String", "Long", "Integer")
	 */
	String getSupportedType();
}
