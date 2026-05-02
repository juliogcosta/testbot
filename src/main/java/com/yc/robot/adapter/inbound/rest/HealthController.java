package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.adapter.outbound.redis.SpecificationLoader;
import com.yc.robot.adapter.outbound.redis.SpecificationLoader.LoadedSpecifications;
import com.yc.robot.config.ApplicationProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller de health check da aplicação.
 */
@Slf4j
@RestController
@RequestMapping("/health")
@RequiredArgsConstructor
public class HealthController {

	private final ApplicationProperties properties;
	private final SpecificationLoader specLoader;

	/**
	 * Health check básico.
	 *
	 * GET /health
	 */
	@GetMapping
	public ResponseEntity<Map<String, Object>> health() {
		Map<String, Object> health = new HashMap<>();
		health.put("status", "UP");
		health.put("application", "exp-robot");
		health.put("version", "0.0.1");
		health.put("description", "Generic CQRS/BPMN test automation tool");

		// Informação sobre especificações carregadas
		if (specLoader.isLoaded()) {
			LoadedSpecifications specs = specLoader.getLoadedSpecifications();
			health.put("specsLoaded", true);
			health.put("writeModelKey", specs.getWriteModelKey());
			health.put("readModelKey", specs.getReadModelKey());
			health.put("processKey", specs.getProcessKey());
		} else {
			health.put("specsLoaded", false);
		}

		return ResponseEntity.ok(health);
	}
}
