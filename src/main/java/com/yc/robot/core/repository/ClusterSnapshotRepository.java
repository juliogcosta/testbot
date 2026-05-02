package com.yc.robot.core.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.core.domain.monitoring.ClusterSnapshot;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Repository para ClusterSnapshots.
 *
 * Armazena snapshots em Redis (cache temporal) e persistência futura em H2.
 * Redis usado para acesso rápido e lista de últimas medições.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class ClusterSnapshotRepository {

	private final RedisTemplate<String, String> redisTemplate;
	private final ObjectMapper objectMapper;

	private static final String KEY_PREFIX = "cluster:monitoring:";
	private static final long TTL_HOURS = 2; // Snapshots expiram após 2 horas

	/**
	 * Salva um snapshot.
	 *
	 * Armazena em Redis como lista (RPUSH).
	 *
	 * @param snapshot ClusterSnapshot a salvar
	 */
	public void save(ClusterSnapshot snapshot) {
		try {
			String key = buildKey(snapshot.getTimelineId());
			String json = objectMapper.writeValueAsString(snapshot);

			// Adicionar à lista (append)
			redisTemplate.opsForList().rightPush(key, json);

			// Definir TTL (apenas na primeira vez)
			if (redisTemplate.opsForList().size(key) == 1) {
				redisTemplate.expire(key, TTL_HOURS, TimeUnit.HOURS);
			}

			log.trace("Snapshot salvo: timelineId={}, sequence={}",
					snapshot.getTimelineId(), snapshot.getMeasurementSequence());

		} catch (Exception e) {
			log.error("Erro ao salvar snapshot: {}", e.getMessage(), e);
		}
	}

	/**
	 * Busca todos os snapshots de uma timeline.
	 *
	 * @param timelineId ID da timeline
	 * @return Lista de snapshots ordenados por measurementSequence
	 */
	public List<ClusterSnapshot> findByTimelineId(String timelineId) {
		try {
			String key = buildKey(timelineId);
			List<String> jsonList = redisTemplate.opsForList().range(key, 0, -1);

			if (jsonList == null || jsonList.isEmpty()) {
				return new ArrayList<>();
			}

			return jsonList.stream()
					.map(this::parseSnapshot)
					.filter(s -> s != null)
					.collect(Collectors.toList());

		} catch (Exception e) {
			log.error("Erro ao buscar snapshots: timelineId={}, erro={}", timelineId, e.getMessage(), e);
			return new ArrayList<>();
		}
	}

	/**
	 * Busca snapshots de uma fase específica.
	 *
	 * @param timelineId ID da timeline
	 * @param phaseIndex Índice da fase
	 * @return Lista de snapshots da fase
	 */
	public List<ClusterSnapshot> findByTimelineIdAndPhaseIndex(String timelineId, int phaseIndex) {
		return findByTimelineId(timelineId).stream()
				.filter(s -> s.getPhaseIndex() != null && s.getPhaseIndex() == phaseIndex)
				.collect(Collectors.toList());
	}

	/**
	 * Busca o snapshot mais recente de uma timeline.
	 *
	 * @param timelineId ID da timeline
	 * @return Snapshot mais recente ou null
	 */
	public ClusterSnapshot findLatest(String timelineId) {
		try {
			String key = buildKey(timelineId);

			// Obter último elemento da lista (índice -1)
			String json = redisTemplate.opsForList().index(key, -1);

			if (json == null) {
				return null;
			}

			return parseSnapshot(json);

		} catch (Exception e) {
			log.error("Erro ao buscar último snapshot: timelineId={}, erro={}", timelineId, e.getMessage(), e);
			return null;
		}
	}

	/**
	 * Remove todos os snapshots de uma timeline.
	 *
	 * @param timelineId ID da timeline
	 */
	public void deleteByTimelineId(String timelineId) {
		try {
			String key = buildKey(timelineId);
			redisTemplate.delete(key);
			log.info("Snapshots removidos: timelineId={}", timelineId);
		} catch (Exception e) {
			log.error("Erro ao remover snapshots: timelineId={}, erro={}", timelineId, e.getMessage(), e);
		}
	}

	/**
	 * Constrói chave Redis para uma timeline.
	 */
	private String buildKey(String timelineId) {
		return KEY_PREFIX + timelineId;
	}

	/**
	 * Parseia JSON para ClusterSnapshot.
	 */
	private ClusterSnapshot parseSnapshot(String json) {
		try {
			return objectMapper.readValue(json, ClusterSnapshot.class);
		} catch (Exception e) {
			log.error("Erro ao parsear snapshot JSON: {}", e.getMessage());
			return null;
		}
	}
}
