package com.yc.robot.core.generator.strategy;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Json (JSON).
 *
 * Gera objetos JSON genéricos (estrutura livre).
 */
@Slf4j
@Component
public class JsonGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Json: {}", attrSpec.getName());
			return null;
		}

		// Gerar objeto JSON genérico baseado em virtualId
		Map<String, Object> jsonValue = new HashMap<>();

		if (context.isDeterministicMode()) {
			jsonValue.put("virtualId", context.getVirtualId());
			jsonValue.put("seed", context.getSeed());
			jsonValue.put("type", "generated");
		} else {
			jsonValue.put("timestamp", System.currentTimeMillis());
			jsonValue.put("random", Math.random());
		}

		log.debug("Json gerado: {} = {}", attrSpec.getName(), jsonValue);
		return jsonValue;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Json".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Json";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
