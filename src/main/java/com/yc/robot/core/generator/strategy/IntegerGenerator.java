package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Integer (INTEGER).
 */
@Slf4j
@Component
public class IntegerGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Integer: {}", attrSpec.getName());
			return null;
		}

		Integer value;
		if (context.isDeterministicMode()) {
			value = context.getVirtualId() + (int) (context.getSeed() % 100);
		} else {
			value = (int) (System.currentTimeMillis() % 1000) + context.getVirtualId();
		}

		log.debug("Integer gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Integer".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Integer";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
