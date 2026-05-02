package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Double (DOUBLE).
 */
@Slf4j
@Component
public class DoubleGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Double: {}", attrSpec.getName());
			return null;
		}

		Double value;
		if (context.isDeterministicMode()) {
			// Modo determinístico: virtualId + seed/1000
			value = (double) context.getVirtualId() + (context.getSeed() % 1000) / 1000.0;
		} else {
			// Modo aleatório
			value = Math.random() * 1000 + context.getVirtualId();
		}

		log.debug("Double gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Double".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Double";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
