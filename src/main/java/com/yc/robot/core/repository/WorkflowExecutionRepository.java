package com.yc.robot.core.repository;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yc.robot.core.domain.workflow.WorkflowExecution;
import com.yc.robot.core.domain.workflow.WorkflowStatus;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Repository em memória para armazenar execuções de workflows.
 *
 * Características:
 * - Thread-safe: Usa ReadWriteLock para acesso concorrente
 * - Persistência: Salva snapshots em JSON após cada modificação
 * - Auto-load: Carrega snapshots no startup (se existirem)
 * - In-memory: Dados principais em ConcurrentHashMap
 *
 * Arquivo de persistência: ./data/workflow-executions.json
 *
 * NOTA: No CICLO 6, será migrado para JPA + H2.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class WorkflowExecutionRepository {

	@Value("${robot.data-dir:./data}")
	private String dataDir;

	private final ObjectMapper objectMapper;

	private static final String FILENAME = "workflow-executions.json";

	private final Map<String, WorkflowExecution> storage = new ConcurrentHashMap<>();
	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	/**
	 * Inicializa repository e carrega snapshots existentes.
	 */
	@PostConstruct
	public void init() {
		log.info("Inicializando WorkflowExecutionRepository (dataDir={})", dataDir);

		// Garantir que diretório existe
		File dir = new File(dataDir);
		if (!dir.exists()) {
			boolean created = dir.mkdirs();
			log.info("Diretório de dados criado: {} (success={})", dataDir, created);
		}

		// Carregar snapshots
		loadFromFile();
	}

	/**
	 * Salva uma execução de workflow.
	 * Se execution já existe (mesmo executionId), atualiza.
	 * Se executionId é null, gera novo UUID.
	 *
	 * @param execution WorkflowExecution a salvar
	 * @return WorkflowExecution salvo (com executionId gerado se necessário)
	 */
	public WorkflowExecution save(WorkflowExecution execution) {
		lock.writeLock().lock();
		try {
			// Gerar executionId se não fornecido
			if (execution.getExecutionId() == null || execution.getExecutionId().isBlank()) {
				String executionId = UUID.randomUUID().toString();
				execution.setExecutionId(executionId);
				log.debug("Execution ID gerado: {}", executionId);
			}

			storage.put(execution.getExecutionId(), execution);
			log.info("WorkflowExecution salvo: executionId={}, status={}",
				execution.getExecutionId(), execution.getStatus());

			// Persistir snapshot
			persistToFile();

			return execution;

		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Busca execução por ID.
	 *
	 * @param executionId ID da execução
	 * @return Optional com WorkflowExecution (empty se não encontrado)
	 */
	public Optional<WorkflowExecution> findById(String executionId) {
		lock.readLock().lock();
		try {
			WorkflowExecution execution = storage.get(executionId);
			return Optional.ofNullable(execution);
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Lista todas execuções.
	 *
	 * @return Lista de WorkflowExecution (cópia, pode ser modificada sem afetar storage)
	 */
	public List<WorkflowExecution> findAll() {
		lock.readLock().lock();
		try {
			return new ArrayList<>(storage.values());
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Lista execuções por status.
	 *
	 * @param status Status a filtrar
	 * @return Lista de WorkflowExecution com status especificado
	 */
	public List<WorkflowExecution> findByStatus(WorkflowStatus status) {
		lock.readLock().lock();
		try {
			return storage.values().stream()
				.filter(exec -> exec.getStatus() == status)
				.toList();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Conta total de execuções.
	 *
	 * @return Número de execuções em memória
	 */
	public long count() {
		lock.readLock().lock();
		try {
			return storage.size();
		} finally {
			lock.readLock().unlock();
		}
	}

	/**
	 * Remove execução por ID.
	 *
	 * @param executionId ID da execução a remover
	 * @return true se removido, false se não encontrado
	 */
	public boolean deleteById(String executionId) {
		lock.writeLock().lock();
		try {
			WorkflowExecution removed = storage.remove(executionId);
			if (removed != null) {
				log.info("WorkflowExecution removido: executionId={}", executionId);
				persistToFile();
				return true;
			}
			return false;
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Remove todas execuções (limpa storage).
	 * CUIDADO: Operação irreversível!
	 */
	public void deleteAll() {
		lock.writeLock().lock();
		try {
			storage.clear();
			log.warn("Todas WorkflowExecutions foram removidas");
			persistToFile();
		} finally {
			lock.writeLock().unlock();
		}
	}

	/**
	 * Persiste snapshot atual em arquivo JSON.
	 */
	private void persistToFile() {
		try {
			Path filePath = Paths.get(dataDir, FILENAME);

			// Configurar ObjectMapper para Java 8 Date/Time
			ObjectMapper mapper = new ObjectMapper();
			mapper.registerModule(new JavaTimeModule());
			mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
			mapper.enable(SerializationFeature.INDENT_OUTPUT);

			// Escrever para arquivo
			mapper.writeValue(filePath.toFile(), storage);

			log.debug("Snapshot persistido: {} execuções em {}", storage.size(), filePath);

		} catch (IOException e) {
			log.error("Erro ao persistir snapshot de WorkflowExecutions: {}", e.getMessage(), e);
			// Não lança exceção - persistência é best-effort
		}
	}

	/**
	 * Carrega snapshot de arquivo JSON (se existir).
	 */
	private void loadFromFile() {
		try {
			Path filePath = Paths.get(dataDir, FILENAME);

			if (!Files.exists(filePath)) {
				log.debug("Nenhum snapshot encontrado em: {}", filePath);
				return;
			}

			// Configurar ObjectMapper para Java 8 Date/Time
			ObjectMapper mapper = new ObjectMapper();
			mapper.registerModule(new JavaTimeModule());

			// Ler arquivo
			Map<String, WorkflowExecution> loaded = mapper.readValue(
				filePath.toFile(),
				mapper.getTypeFactory().constructMapType(
					ConcurrentHashMap.class,
					String.class,
					WorkflowExecution.class
				)
			);

			storage.clear();
			storage.putAll(loaded);

			log.info("Snapshot carregado: {} execuções de {}", storage.size(), filePath);

		} catch (IOException e) {
			log.error("Erro ao carregar snapshot de WorkflowExecutions: {}", e.getMessage(), e);
			// Não lança exceção - se snapshot inválido, começa com storage vazio
		}
	}
}
