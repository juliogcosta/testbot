package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Float (FLOAT).
 */
@Slf4j
@Component
public class FloatGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Float: {}", attrSpec.getName());
			return null;
		}

		Float value;
		if (context.isDeterministicMode()) {
			// Modo determinístico: virtualId + seed/100
			value = (float) (context.getVirtualId() + (context.getSeed() % 100) / 100.0);
		} else {
			// Modo aleatório
			value = (float) (Math.random() * 100 + context.getVirtualId());
		}

		log.debug("Float gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Float".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Float";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
