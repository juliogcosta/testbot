package com.yc.robot.core.repository;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yc.robot.core.domain.timeline.TimelineBatchExecution;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;

/**
 * Repositório em memória para Timeline executions (thread-safe).
 *
 * Características:
 * - Thread-safe via ReadWriteLock
 * - Persistência em memória via ConcurrentHashMap
 * - Persistência em disco via JSON (auto-save após cada operação)
 * - Auto-load no startup
 *
 * Baseado em WorkflowExecutionRepository (mesmos padrões).
 *
 * CICLO 11 - Timeline Batch Executor
 * CICLO 12 - Persistência Automática JSON
 */
@Slf4j
@Component
public class TimelineBatchExecutionRepository {

	private final Map<String, TimelineBatchExecution> executions = new ConcurrentHashMap<>();
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	@Value("${robot.data-dir:./data}")
	private String dataDir;

	private final ObjectMapper objectMapper;

	public TimelineBatchExecutionRepository() {
		this.objectMapper = new ObjectMapper();
		this.objectMapper.registerModule(new JavaTimeModule());
		this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
		this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
	}

	/**
	 * Carrega timeline executions do arquivo JSON no startup.
	 */
	@PostConstruct
	public void init() {
		loadFromJson();
	}

	/**
	 * Salva ou atualiza timeline execution.
	 *
	 * Thread-safe via WriteLock.
	 * Auto-persiste em JSON após save.
	 *
	 * @param execution TimelineBatchExecution a salvar
	 * @return TimelineBatchExecution salvo (mesmo objeto)
	 */
	public TimelineBatchExecution save(TimelineBatchExecution execution) {
		lock.writeLock().lock();
		try {
			executions.put(execution.getTimelineId(), execution);
			log.debug("Timeline execution salvo: timelineId={}, status={}",
					execution.getTimelineId(), execution.getStatus());

			// Persistir em JSON automaticamente
			persistToJson();

			return execution;

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Busca timeline execution por ID.
	 *
	 * Thread-safe via ReadLock.
	 *
	 * @param timelineId ID da timeline
	 * @return TimelineBatchExecution ou null se não encontrado
	 */
	public TimelineBatchExecution findById(String timelineId) {
		lock.readLock().lock();
		try {
			return executions.get(timelineId);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Retorna todas timeline executions.
	 *
	 * Thread-safe via ReadLock.
	 *
	 * @return Lista de timeline executions (cópia)
	 */
	public List<TimelineBatchExecution> findAll() {
		lock.readLock().lock();
		try {
			return new ArrayList<>(executions.values());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Remove timeline execution por ID.
	 *
	 * Thread-safe via WriteLock.
	 * Auto-persiste em JSON após delete.
	 *
	 * @param timelineId ID da timeline a remover
	 * @return true se removido, false se não encontrado
	 */
	public boolean deleteById(String timelineId) {
		lock.writeLock().lock();
		try {
			TimelineBatchExecution removed = executions.remove(timelineId);
			boolean deleted = removed != null;

			if (deleted) {
				log.info("Timeline execution removido: timelineId={}", timelineId);
				// Atualizar JSON snapshot
				persistToJson();
			} else {
				log.warn("Timeline execution não encontrado para remoção: timelineId={}", timelineId);
			}

			return deleted;

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Retorna total de timeline executions armazenadas.
	 *
	 * Thread-safe via ReadLock.
	 *
	 * @return Total de executions
	 */
	public int count() {
		lock.readLock().lock();
		try {
			return executions.size();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Remove todas timeline executions.
	 *
	 * Thread-safe via WriteLock.
	 *
	 * Útil para testes.
	 */
	public void clear() {
		lock.writeLock().lock();
		try {
			int count = executions.size();
			executions.clear();
			log.warn("Todas timeline executions removidas: {} executions", count);
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Busca timelines por status.
	 *
	 * Thread-safe via ReadLock.
	 *
	 * @param status Status a filtrar (RUNNING, COMPLETED, etc.)
	 * @return Lista de timelines com o status especificado
	 */
	public List<TimelineBatchExecution> findByStatus(com.yc.robot.core.domain.timeline.TimelineStatus status) {
		lock.readLock().lock();
		try {
			return executions.values().stream()
					.filter(exec -> exec.getStatus() == status)
					.toList();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Persiste timeline executions em arquivo JSON.
	 *
	 * Thread-safe (chamado dentro de WriteLock).
	 * Salva em ./data/timeline-executions.json
	 */
	private void persistToJson() {
		try {
			// Criar diretório se não existir
			Path dirPath = Paths.get(dataDir);
			if (!Files.exists(dirPath)) {
				Files.createDirectories(dirPath);
				log.info("Diretório criado: {}", dataDir);
			}

			// Salvar JSON
			Path filePath = Paths.get(dataDir, "timeline-executions.json");
			objectMapper.writeValue(filePath.toFile(), executions);

			log.debug("Timeline executions persistidas em JSON: {} executions", executions.size());

		} catch (IOException e) {
			log.error("Erro ao persistir timeline executions em JSON: {}", e.getMessage(), e);
			// Não propaga exceção para não quebrar operação principal
		}
	}

	/**
	 * Carrega timeline executions do arquivo JSON.
	 *
	 * Thread-safe (chamado no startup antes de qualquer acesso).
	 * Carrega de ./data/timeline-executions.json
	 */
	private void loadFromJson() {
		try {
			Path filePath = Paths.get(dataDir, "timeline-executions.json");
			File file = filePath.toFile();

			if (!file.exists()) {
				log.info("Arquivo de timeline executions não encontrado: {} (primeira execução)", filePath);
				return;
			}

			// Carregar JSON
			@SuppressWarnings("unchecked")
			Map<String, TimelineBatchExecution> loaded = objectMapper.readValue(
					file,
					objectMapper.getTypeFactory().constructMapType(
							ConcurrentHashMap.class,
							String.class,
							TimelineBatchExecution.class
					)
			);

			executions.putAll(loaded);
			log.info("Timeline executions carregadas do JSON: {} executions", loaded.size());

		} catch (IOException e) {
			log.error("Erro ao carregar timeline executions do JSON: {}", e.getMessage(), e);
			// Continua com mapa vazio (não quebra startup)
		}
	}
}
