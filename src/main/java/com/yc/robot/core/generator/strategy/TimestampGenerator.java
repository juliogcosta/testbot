package com.yc.robot.core.generator.strategy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Timestamp (TIMESTAMP).
 *
 * Formato: ISO-8601 com timezone UTC (ex: "2026-02-25T14:30:00Z")
 */
@Slf4j
@Component
public class TimestampGenerator implements DataGeneratorStrategy {

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Timestamp: {}", attrSpec.getName());
			return null;
		}

		Instant timestamp;
		if (context.isDeterministicMode()) {
			// Modo determinístico: now + virtualId horas
			timestamp = Instant.now().plus(context.getVirtualId(), ChronoUnit.HOURS);
		} else {
			// Modo aleatório: now
			timestamp = Instant.now();
		}

		String value = timestamp.toString();
		log.debug("Timestamp gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Timestamp".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Timestamp";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
