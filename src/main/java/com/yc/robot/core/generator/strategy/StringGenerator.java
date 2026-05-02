package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo String (VARCHAR).
 *
 * Geração genérica:
 * - "String_<virtualId>_<seed>"
 * - Respeita constraint 'length' (trunca se necessário)
 * - Respeita 'nullable' (nunca retorna null se nullable=false)
 */
@Slf4j
@Component
public class StringGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		// Se nullable=true e context permite null (modo não-estrito), pode retornar null aleatoriamente
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para String: {}", attrSpec.getName());
			return null;
		}

		// Gerar string genérica baseada em virtualId e seed
		String value;
		if (context.isDeterministicMode()) {
			value = String.format("String_%d_%d", context.getVirtualId(), context.getSeed());
		} else {
			value = String.format("String_%d_%d", context.getVirtualId(), System.currentTimeMillis());
		}

		// Respeitar constraint 'length'
		Integer maxLength = attrSpec.getLength();
		if (maxLength != null && value.length() > maxLength) {
			value = value.substring(0, maxLength);
			log.debug("String truncada para length={}: {}", maxLength, value);
		}

		log.debug("String gerada: {} = '{}'", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "String".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "String";
	}

	/**
	 * Decide se deve gerar null (10% de chance em modo não-determinístico).
	 */
	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			// Modo determinístico: seed determina se é null
			return (context.getSeed() % 10) == 0;
		} else {
			// Modo aleatório: 10% de chance
			return Math.random() < 0.1;
		}
	}
}
