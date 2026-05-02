package com.yc.robot.core.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.adapter.outbound.ecom.EcomSuporteClient;
import com.yc.robot.core.domain.workflow.WorkflowStep;
import com.yc.robot.core.generator.context.GenerationContext;
import com.yc.robot.core.repository.VirtualEntityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * Executor para steps de criação de entidades (stepType="entity-create").
 *
 * Roteia requisições para:
 * - EntityController (persistence-crs) se robot.ecom-atendimento.enabled = false
 *   - Usa EntityOperationExecutor + DataGenerator (auto-generation)
 *   - Mode manual NÃO suportado (payload é ignorado)
 *   - Requer virtualId único (gerado automaticamente)
 *   - Retorna: {virtualId: int, id: Long, entityName: String, status: "SUCCESS"}
 *
 * - EcomEntityController (ecom.suporte) se robot.ecom-atendimento.enabled = true
 *   - Aceita payload completo (mode manual/auto)
 *   - Retorna: {id: Integer/Long, ...outros campos}
 *
 * Suporta entidades: cliente, prestador, servico, servicodeprestador, veiculo
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EntityStepExecutor {

	private final EcomSuporteClient ecomSuporteClient;
	private final EntityOperationExecutor entityOperationExecutor;
	private final VirtualEntityRepository virtualEntityRepository;
	private final ObjectMapper objectMapper;

	@Value("${robot.ecom-atendimento.enabled:false}")
	private boolean ecomAtendimentoEnabled;

	// Contador para gerar virtualIds únicos (para EntityController)
	private final java.util.concurrent.atomic.AtomicInteger virtualIdCounter = new java.util.concurrent.atomic.AtomicInteger(1000);

	/**
	 * Executa step de criação de entidade.
	 *
	 * @param step WorkflowStep com stepType="entity-create"
	 * @param authToken Token de autenticação (Bearer) - obrigatório apenas para ecom.suporte
	 * @param tenantId Tenant ID
	 * @return Map com resultado da criação (id, data, etc)
	 * @throws IllegalArgumentException se entityName inválido
	 * @throws RuntimeException se falha na criação
	 */
	public Map<String, Object> executeEntityCreate(WorkflowStep step, String authToken, String tenantId) {
		log.info("Executando entity-create: entityName={}, mode={}, tenantId={}, ecomAtendimentoEnabled={}",
				step.getEntityName(), step.getMode(), tenantId, ecomAtendimentoEnabled);

		// 1. Validar entityName
		String entityName = step.getEntityName();
		if (entityName == null || entityName.trim().isEmpty()) {
			throw new IllegalArgumentException("entityName é obrigatório para stepType='entity-create'");
		}

		// 2. Rotear baseado em configuração
		Map<String, Object> result;

		if (ecomAtendimentoEnabled) {
			// EcomSuporteClient espera nome PLURAL (clientes, prestadores, etc)
			String normalizedEntityName = normalizeEntityName(entityName);

			// Validar authToken (obrigatório para ecom.suporte)
			if (authToken == null || authToken.trim().isEmpty()) {
				throw new IllegalStateException(
					"Token de autenticação é obrigatório para ecom.suporte. Execute POST /auth/login antes de executar workflows com entity-create.");
			}

			// 3. Gerar ou usar payload fornecido
			Map<String, Object> entityData = buildEntityPayload(step);

			// 3.1. Serializar campos JSON complexos (endereco, etc) como String JSON
			entityData = serializeJsonFields(entityData, normalizedEntityName);

			log.info("Roteando para ecom.suporte (ecomAtendimentoEnabled=true): entityType={}", normalizedEntityName);

			// Popular ExecutionContext para rastreamento HTTP
			// WorkflowExecutor já setou executionId/stepId/phaseIndex/phaseName
			// Aqui atualizamos commandName (usando entityName) para métricas HTTP
			ExecutionContext.Context currentCtx = ExecutionContext.get();
			if (currentCtx != null) {
				ExecutionContext.set(
					currentCtx.getExecutionId(),
					currentCtx.getStepId(),
					null,  // boundedContext não se aplica a entity-create
					null,  // aggregateName não se aplica
					step.getEntityName(),  // commandName = entityName para entity-create
					tenantId,
					null,  // toElement não se aplica
					currentCtx.getPhaseIndex(),
					currentCtx.getPhaseName()
				);
			}

			result = ecomSuporteClient.create(normalizedEntityName, entityData, authToken, tenantId);
		} else {
			// EntityController espera nome SINGULAR original (cliente, prestador, etc)
			log.info("Roteando para persistence-crs via EntityController (ecomAtendimentoEnabled=false): entityName={}", entityName);

			// EntityController usa abordagem diferente:
			// - Requer virtualId (não aceita payload manual)
			// - Sempre usa DataGenerator para auto-generation
			// - Retorna: {virtualId: int, id: Long, entityName: String, status: "SUCCESS"}

			String mode = step.getMode() != null ? step.getMode() : "auto";

			if ("manual".equals(mode)) {
				log.warn("Mode 'manual' não suportado com EntityController (persistence-crs). " +
						"EntityController sempre usa auto-generation. Payload fornecido será ignorado.");
			}

			// Gerar virtualId único para esta entidade
			int virtualId = virtualIdCounter.getAndIncrement();

			// Construir contexto de geração
			GenerationContext context = GenerationContext.builder()
					.virtualId(virtualId)
					.tenantId(tenantId)
					.deterministicMode(true)
					.strictMode(true)
					.build();

			log.info("Chamando EntityOperationExecutor.executeCreate: virtualId={}, entityName={}, tenantId={}",
					virtualId, entityName, tenantId);

			// Chamar EntityOperationExecutor (usa DataGenerator internamente)
			result = entityOperationExecutor.executeCreate(virtualId, entityName, context);

			log.info("EntityController retornou: virtualId={}, id={}, status={}",
					result.get("virtualId"), result.get("id"), result.get("status"));
		}

		log.info("Entity criada com sucesso: entityName={}, id={}", entityName, result.get("id"));
		return result;
	}

	/**
	 * Normaliza nome da entidade para formato plural consistente.
	 *
	 * @param entityName Nome da entidade (cliente, clientes, prestador, etc)
	 * @return Nome normalizado (clientes, prestadores, servicos, servicodeprestador, veiculos)
	 */
	private String normalizeEntityName(String entityName) {
		String normalized = entityName.toLowerCase().trim();

		// Mapeamento singular → plural
		Map<String, String> singularToPlural = Map.of(
				"cliente", "clientes",
				"prestador", "prestadores",
				"servico", "servicos",
				"veiculo", "veiculos"
		);

		// Se já está no plural, retornar
		if (normalized.endsWith("s") || normalized.equals("servicodeprestador")) {
			return normalized;
		}

		// Se está no singular, converter para plural
		return singularToPlural.getOrDefault(normalized, normalized);
	}

	/**
	 * Constrói payload da entidade baseado em mode (auto/manual).
	 *
	 * @param step WorkflowStep
	 * @return Map com dados da entidade
	 */
	private Map<String, Object> buildEntityPayload(WorkflowStep step) {
		String mode = step.getMode() != null ? step.getMode() : "auto";

		if ("manual".equals(mode)) {
			// Modo manual: usar payload fornecido
			if (step.getPayload() == null || step.getPayload().isEmpty()) {
				throw new IllegalArgumentException(
						"mode='manual' requer campo 'payload' preenchido com dados da entidade");
			}

			log.debug("Usando payload manual: {}", step.getPayload());
			return step.getPayload();

		} else {
			// Modo auto: gerar payload automaticamente
			log.info("Modo auto: gerando payload automaticamente para entityName={}", step.getEntityName());

			// TODO: Integrar com DataGenerator para gerar dados sintéticos
			// Por enquanto, retornar payload mínimo

			Map<String, Object> autoPayload = new HashMap<>();
			String entityName = step.getEntityName();

			switch (normalizeEntityName(entityName)) {
				case "clientes":
					autoPayload.put("nome", "Cliente Auto " + System.currentTimeMillis());
					autoPayload.put("email", "cliente" + System.currentTimeMillis() + "@test.com");
					// Campos JSONB obrigatórios
					autoPayload.put("telefone", Map.of("numero", "11999999999", "tipo", "CELULAR"));
					autoPayload.put("docfiscal", Map.of("tipo", "CPF", "doc", generateRandomCpf()));
					autoPayload.put("endereco", Map.of(
						"tipo", "residencial",
						"logradouro", "Rua Auto",
						"numero", "100",
						"bairro", "Centro",
						"complemento", "",
						"cidade", "São Paulo",
						"estado", "SP",
						"cep", "01000-000"
					));
					break;

				case "prestadores":
					autoPayload.put("nome", "Prestador Auto " + System.currentTimeMillis());
					autoPayload.put("email", "prestador" + System.currentTimeMillis() + "@test.com");
					// Campos JSONB obrigatórios (mesma estrutura de clientes)
					autoPayload.put("telefone", Map.of("numero", "11988888888", "tipo", "CELULAR"));
					autoPayload.put("docfiscal", Map.of("tipo", "CPF", "doc", generateRandomCpf()));
					autoPayload.put("endereco", Map.of(
						"tipo", "comercial",
						"logradouro", "Av Auto",
						"numero", "200",
						"bairro", "Centro",
						"complemento", "Sala 10",
						"cidade", "São Paulo",
						"estado", "SP",
						"cep", "01000-000"
					));
					break;

				case "servicos":
					autoPayload.put("descricao", "Servico Auto " + System.currentTimeMillis());
					autoPayload.put("valor", 100.0);
					break;

				case "veiculos":
					autoPayload.put("placa", generateRandomPlaca());
					autoPayload.put("modelo", "Modelo Auto");
					break;

				case "servicodeprestador":
					autoPayload.put("descricao", "ServicodePrestador Auto " + System.currentTimeMillis());
					break;

				default:
					throw new IllegalArgumentException("entityName não suportado: " + entityName +
							". Valores aceitos: cliente, prestador, servico, veiculo, servicodeprestador");
			}

			log.debug("Payload auto gerado: {}", autoPayload);
			return autoPayload;
		}
	}

	/**
	 * Gera CPF randômico (apenas para testes - não validado).
	 *
	 * @return CPF no formato 11 dígitos
	 */
	private String generateRandomCpf() {
		long timestamp = System.currentTimeMillis();
		String cpf = String.valueOf(timestamp).substring(0, 11);
		// Pad com zeros se necessário
		return String.format("%011d", Long.parseLong(cpf));
	}

	/**
	 * Gera placa randômica (formato antigo ABC1234).
	 *
	 * @return Placa aleatória
	 */
	private String generateRandomPlaca() {
		long timestamp = System.currentTimeMillis();
		String letters = "ABC";
		String numbers = String.valueOf(timestamp % 10000);
		return letters + String.format("%04d", Integer.parseInt(numbers));
	}

	/**
	 * Serializa campos JSON complexos como String JSON.
	 *
	 * Alguns campos do PostgreSQL (como "endereco" em cliente) são do tipo JSONB,
	 * mas a API Spring Boot espera receber String JSON, não objeto.
	 *
	 * Exemplo:
	 * - Input: {"endereco": {"logradouro": "Rua X", "numero": "123"}}
	 * - Output: {"endereco": "{\"logradouro\":\"Rua X\",\"numero\":\"123\"}"}
	 *
	 * @param entityData Payload original
	 * @param normalizedEntityName Nome da entidade normalizado (clientes, prestadores, etc)
	 * @return Payload com campos JSON serializados como String
	 */
	private Map<String, Object> serializeJsonFields(Map<String, Object> entityData, String normalizedEntityName) {
		Map<String, Object> serialized = new HashMap<>(entityData);

		// Entidades com campos JSONB: clientes, prestadores (mesma estrutura)
		if ("clientes".equals(normalizedEntityName) || "prestadores".equals(normalizedEntityName)) {
			// Campos JSONB: endereco, telefone, docfiscal, whatsapp

			// Campo "endereco" (obrigatório)
			if (entityData.containsKey("endereco") && entityData.get("endereco") instanceof Map) {
				serialized.put("endereco", serializeToJson("endereco", entityData.get("endereco")));
			}

			// Campo "telefone" (obrigatório)
			if (entityData.containsKey("telefone")) {
				Object telefoneValue = entityData.get("telefone");
				// Se é Map (objeto JSON), serializar. Se já é String, manter.
				if (telefoneValue instanceof Map) {
					serialized.put("telefone", serializeToJson("telefone", telefoneValue));
				}
			}

			// Campo "docfiscal" (obrigatório)
			if (entityData.containsKey("docfiscal")) {
				Object docfiscalValue = entityData.get("docfiscal");
				// Se é Map (objeto JSON), serializar. Se já é String, manter.
				if (docfiscalValue instanceof Map) {
					serialized.put("docfiscal", serializeToJson("docfiscal", docfiscalValue));
				}
			}

			// Campo "whatsapp" (opcional)
			if (entityData.containsKey("whatsapp") && entityData.get("whatsapp") instanceof Map) {
				serialized.put("whatsapp", serializeToJson("whatsapp", entityData.get("whatsapp")));
			}
		}

		// TODO: Adicionar outros campos JSONB de outras entidades conforme necessário (servicos, veiculos, etc)

		return serialized;
	}

	/**
	 * Serializa um objeto para String JSON.
	 *
	 * @param fieldName Nome do campo (para log)
	 * @param value Valor a serializar
	 * @return String JSON
	 */
	private String serializeToJson(String fieldName, Object value) {
		try {
			String json = objectMapper.writeValueAsString(value);
			log.debug("Campo '{}' serializado como JSON: {}", fieldName, json);
			return json;
		} catch (Exception e) {
			log.error("Erro ao serializar campo '{}' como JSON", fieldName, e);
			throw new RuntimeException("Falha ao serializar campo '" + fieldName + "': " + e.getMessage(), e);
		}
	}
}
