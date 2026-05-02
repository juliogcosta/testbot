package com.yc.robot.core.generator.strategy;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Text (TEXT).
 *
 * Gera textos mais longos (100-500 caracteres) tipo Lorem Ipsum.
 */
@Slf4j
@Component
public class TextGenerator implements DataGeneratorStrategy {

	private static final String LOREM_IPSUM = "Lorem ipsum dolor sit amet, consectetur adipiscing elit. "
			+ "Sed do eiusmod tempor incididunt ut labore et dolore magna aliqua. "
			+ "Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris. "
			+ "Duis aute irure dolor in reprehenderit in voluptate velit esse cillum. "
			+ "Excepteur sint occaecat cupidatat non proident, sunt in culpa qui officia. "
			+ "Deserunt mollit anim id est laborum.";

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Text: {}", attrSpec.getName());
			return null;
		}

		// Gerar texto baseado em virtualId
		String value;
		if (context.isDeterministicMode()) {
			// Modo determinístico: mesmo texto + virtualId
			int length = 100 + (context.getVirtualId() * 10) % 400; // 100-500 caracteres
			value = String.format("Text_%d: %s", context.getVirtualId(),
					LOREM_IPSUM.substring(0, Math.min(length, LOREM_IPSUM.length())));
		} else {
			// Modo aleatório: texto completo ou parte dele
			int length = (int) (Math.random() * 400) + 100;
			value = LOREM_IPSUM.substring(0, Math.min(length, LOREM_IPSUM.length()));
		}

		log.debug("Text gerado: {} = '{}...' ({} caracteres)",
				attrSpec.getName(), value.substring(0, Math.min(50, value.length())), value.length());
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Text".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Text";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
