package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Boolean (BOOLEAN).
 */
@Slf4j
@Component
public class BooleanGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Boolean: {}", attrSpec.getName());
			return null;
		}

		Boolean value;
		if (context.isDeterministicMode()) {
			// Modo determinístico: virtualId par = true, ímpar = false
			value = (context.getVirtualId() % 2) == 0;
		} else {
			// Modo aleatório: 50% de chance
			value = Math.random() < 0.5;
		}

		log.debug("Boolean gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Boolean".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Boolean";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
