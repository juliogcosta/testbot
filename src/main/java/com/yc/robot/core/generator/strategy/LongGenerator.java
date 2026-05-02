package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Long (BIGINT).
 *
 * Geração genérica:
 * - Usa virtualId como base
 * - Se determinístico: combina virtualId + seed
 * - Se aleatório: usa timestamp
 */
@Slf4j
@Component
public class LongGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Long: {}", attrSpec.getName());
			return null;
		}

		Long value;
		if (context.isDeterministicMode()) {
			// Modo determinístico: combina virtualId + seed
			value = (long) context.getVirtualId() + (context.getSeed() % 1000);
		} else {
			// Modo aleatório: usa timestamp
			value = System.currentTimeMillis() % 10000 + context.getVirtualId();
		}

		log.debug("Long gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Long".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Long";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
