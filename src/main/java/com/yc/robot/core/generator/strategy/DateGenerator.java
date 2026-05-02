package com.yc.robot.core.generator.strategy;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

import com.yc.robot.core.domain.spec.AttributeSpec;
import com.yc.robot.core.generator.context.GenerationContext;

import lombok.extern.slf4j.Slf4j;

/**
 * Generator para tipo Date (DATE).
 *
 * Formato: ISO-8601 Date (ex: "2026-02-25")
 */
@Slf4j
@Component
public class DateGenerator implements DataGeneratorStrategy {

	private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

	@Override
	public Object generate(AttributeSpec attrSpec, GenerationContext context) {
		if (attrSpec.isNullable() && !context.isStrictMode() && shouldGenerateNull(context)) {
			log.debug("Gerando null para Date: {}", attrSpec.getName());
			return null;
		}

		LocalDate date;
		if (context.isDeterministicMode()) {
			// Modo determinístico: data atual + virtualId dias
			date = LocalDate.now().plusDays(context.getVirtualId());
		} else {
			// Modo aleatório: data atual
			date = LocalDate.now();
		}

		String value = date.format(FORMATTER);
		log.debug("Date gerado: {} = {}", attrSpec.getName(), value);
		return value;
	}

	@Override
	public boolean supports(AttributeSpec attrSpec, GenerationContext context) {
		return "Date".equals(attrSpec.getType());
	}

	@Override
	public String getSupportedType() {
		return "Date";
	}

	private boolean shouldGenerateNull(GenerationContext context) {
		if (context.isDeterministicMode()) {
			return (context.getSeed() % 10) == 0;
		} else {
			return Math.random() < 0.1;
		}
	}
}
