package com.yc.robot.core.domain.metrics;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Entidade JPA para rastreamento detalhado de TODAS as requisições HTTP externas.
 *
 * Captura métricas de:
 * - Maestro (motor BPMN)
 * - persistence-crs (write model / comandos CQRS)
 * - persistence-q (read model / consultas)
 * - auth-server (autenticação)
 *
 * Dados coletados:
 * - Timing: requestTime, responseTime, durationMs
 * - Tamanho: requestSizeBytes, responseSizeBytes
 * - Resultado: httpStatusCode, resultType (SUCCESS/ERROR)
 * - Classificação: serviceType, boundedContext, aggregateName, commandName
 * - Rastreamento: executionId, stepId (vinculação com workflows)
 *
 * CICLO 10: Métricas HTTP Detalhadas
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "http_request_metrics", indexes = {
		@Index(name = "idx_execution_id", columnList = "execution_id"),
		@Index(name = "idx_service_type", columnList = "service_type"),
		@Index(name = "idx_bounded_context_aggregate", columnList = "bounded_context,aggregate_name"),
		@Index(name = "idx_request_time", columnList = "request_time"),
		@Index(name = "idx_result_type", columnList = "result_type")
})
public class HttpRequestMetric {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	// ==================== Rastreamento de Execução ====================

	/**
	 * ID da execução de workflow que originou esta requisição.
	 * null se requisição não for parte de workflow (ex: health check).
	 */
	@Column(name = "execution_id", length = 36)
	private String executionId;

	/**
	 * ID do step dentro do workflow.
	 * null se requisição não for parte de workflow.
	 */
	@Column(name = "step_id")
	private Integer stepId;

	/**
	 * Índice da fase da timeline batch (0, 1, 2, ...).
	 * null se requisição não for parte de timeline batch.
	 */
	@Column(name = "phase_index")
	private Integer phaseIndex;

	/**
	 * Nome descritivo da fase da timeline batch.
	 * Exemplo: "Fase 1 - Carga Leve", "Fase 2 - Carga Maestro"
	 * null se requisição não for parte de timeline batch.
	 */
	@Column(name = "phase_name", length = 200)
	private String phaseName;

	// ==================== Classificação da Requisição ====================

	/**
	 * Tipo de serviço externo chamado.
	 * Valores: "MAESTRO", "PERSISTENCE_CRS", "PERSISTENCE_Q", "AUTH"
	 */
	@Column(name = "service_type", nullable = false, length = 50)
	private String serviceType;

	/**
	 * Método HTTP usado.
	 * Valores: "GET", "POST", "PUT", "DELETE", etc.
	 */
	@Column(name = "http_method", nullable = false, length = 10)
	private String httpMethod;

	/**
	 * URL completa da requisição.
	 * Exemplo: "http://localhost:8035/process/execute"
	 */
	@Column(name = "request_url", nullable = false, length = 1000)
	private String requestUrl;

	// ==================== Classificação Específica (Maestro/CQRS) ====================

	/**
	 * Elemento BPMN executado (apenas para Maestro).
	 * Formato: {Pool}.{Lane}.{ElementType}.{ElementName}
	 * Exemplo: "Suporte.Cliente.startEvent.Iniciar Solicitacao"
	 * null para outros serviços.
	 */
	@Column(name = "to_element", length = 500)
	private String toElement;

	/**
	 * Bounded context do comando/agregado.
	 * Exemplo: "assistencia", "vendas"
	 * null se não aplicável.
	 */
	@Column(name = "bounded_context", length = 100)
	private String boundedContext;

	/**
	 * Nome do agregado.
	 * Exemplo: "atendimento", "pedido"
	 * null se não aplicável.
	 */
	@Column(name = "aggregate_name", length = 100)
	private String aggregateName;

	/**
	 * Nome do comando executado.
	 * Exemplo: "solicitar", "ajustar", "confirmar"
	 * null se não for comando (ex: consulta).
	 */
	@Column(name = "command_name", length = 100)
	private String commandName;

	// ==================== Timing (Dados Principais) ====================

	/**
	 * Momento EXATO em que a requisição foi enviada.
	 * Precisão: milissegundos (Instant).
	 */
	@Column(name = "request_time", nullable = false)
	private Instant requestTime;

	/**
	 * Momento EXATO em que a resposta foi recebida.
	 * Precisão: milissegundos (Instant).
	 */
	@Column(name = "response_time", nullable = false)
	private Instant responseTime;

	/**
	 * Tempo decorrido entre envio e recebimento (em milissegundos).
	 * Calculado: responseTime - requestTime.
	 */
	@Column(name = "duration_ms", nullable = false)
	private Long durationMs;

	// ==================== Tamanho de Dados ====================

	/**
	 * Tamanho do payload ENVIADO (em bytes).
	 * null se não foi possível calcular (ex: stream).
	 */
	@Column(name = "request_size_bytes")
	private Long requestSizeBytes;

	/**
	 * Tamanho da resposta RECEBIDA (em bytes).
	 * null se não foi possível calcular.
	 */
	@Column(name = "response_size_bytes")
	private Long responseSizeBytes;

	// ==================== Resultado ====================

	/**
	 * HTTP Status Code retornado.
	 * Exemplos: 200, 201, 400, 401, 500, etc.
	 */
	@Column(name = "http_status_code", nullable = false)
	private Integer httpStatusCode;

	/**
	 * Classificação do resultado baseado no status code.
	 * Valores:
	 * - "SUCCESS" (2xx)
	 * - "CLIENT_ERROR" (4xx)
	 * - "SERVER_ERROR" (5xx)
	 * - "REDIRECT" (3xx)
	 * - "UNKNOWN" (outros)
	 */
	@Column(name = "result_type", nullable = false, length = 20)
	private String resultType;

	/**
	 * Mensagem de erro (se requisição falhou).
	 * Contém exceção ou corpo da resposta de erro.
	 * null se sucesso.
	 */
	@Column(name = "error_message", length = 2000)
	private String errorMessage;

	// ==================== Metadados ====================

	/**
	 * Tenant ID associado à requisição.
	 * null se não aplicável.
	 */
	@Column(name = "tenant_id", length = 36)
	private String tenantId;

	/**
	 * Timestamp de criação da métrica no banco.
	 */
	@Column(name = "created_at", nullable = false)
	private Instant createdAt;
}
