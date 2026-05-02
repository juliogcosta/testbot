package com.yc.robot.adapter.outbound.maestro;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yc.robot.core.domain.maestro.MaestroRequest;
import com.yc.robot.core.domain.maestro.MaestroResponse;
import com.yc.robot.core.service.AuthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Cliente HTTP para comunicação com o Maestro (motor BPMN).
 *
 * Endpoint: POST http://localhost:8035/process/execute
 *
 * Headers obrigatórios:
 * - Authorization: Bearer {token}
 * - X-Tenant-PID: {tenantPid} (identificador da especificação BPMN no Redis)
 * - Content-Type: application/json
 *
 * IMPORTANTE: Este cliente NÃO modifica nenhum componente existente do exp-robot.
 * É um componente isolado para suporte ao CICLO 8 (Maestro).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MaestroClient {

    @Qualifier("maestroWebClient")
    private final WebClient maestroWebClient;

    private final AuthService authService;
    private final ObjectMapper objectMapper;

    /**
     * Executa comando BPMN via Maestro.
     *
     * @param request MaestroRequest (toElement, data, processInstance)
     * @param tenantPid Tenant PID (identificador da especificação BPMN)
     * @return MaestroResponse (statusCode, processInstance, status, eventType, data, etc.)
     * @throws IllegalStateException se usuário não autenticado ou erro na requisição
     */
    public MaestroResponse executeCommand(MaestroRequest request, String tenantPid) {
        log.info("Executando comando via Maestro: toElement={}, processInstance={}, tenantPid={}",
                request.getToElement(), request.getProcessInstance(), tenantPid);

        if (request == null) {
            throw new IllegalArgumentException("MaestroRequest não pode ser null");
        }

        if (tenantPid == null || tenantPid.isBlank()) {
            throw new IllegalArgumentException("TenantPid não pode ser null ou vazio");
        }

        long startTime = System.currentTimeMillis();

        try {
            // CRÍTICO: Remover _isReference de TODOS os níveis do payload ANTES de enviar ao Maestro
            if (request.getData() != null) {
                removeIsReferenceRecursively(request.getData());
                log.debug("Campo '_isReference' removido recursivamente do payload");
            }

            String token = getCurrentToken();

            log.info("=== ENVIANDO REQUEST PARA MAESTRO ===");
            log.info("URL: POST /process/execute");
            log.info("toElement: {}", request.getToElement());
            log.info("processInstance: {}", request.getProcessInstance());
            log.info("tenantPid: {}", tenantPid);
            log.info("payload fields: {}", request.getData() != null ? request.getData().keySet() : "null");

            // VERIFICAÇÃO CRÍTICA: Campo "id" está presente no payload?
            if (request.getData() != null) {
                boolean hasId = request.getData().containsKey("id");
                Object idValue = request.getData().get("id");
                log.info("✅ VERIFICAÇÃO: payload contém campo 'id'? {} - Valor: {}", hasId, idValue);

                boolean hasStatus = request.getData().containsKey("status");
                Object statusValue = request.getData().get("status");
                log.info("✅ VERIFICAÇÃO: payload contém campo 'status'? {} - Valor: {}", hasStatus, statusValue);

                if (request.getProcessInstance() != null && !hasId) {
                    log.error("❌ ERRO: Comando de TRANSIÇÃO (processInstance != null) MAS payload NÃO contém campo 'id'!");
                }
            }

            log.info("📤 PAYLOAD COMPLETO ENVIADO AO MAESTRO: {}", request.getData());

            // 🔵 EXP-ROBOT → MAESTRO: Log do MaestroRequest completo serializado
            try {
                String requestJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(request);
                log.info("🔵 EXP-ROBOT → MAESTRO - MaestroRequest COMPLETO:\n{}", requestJson);
            } catch (Exception e) {
                log.warn("Erro ao serializar MaestroRequest para log: {}", e.getMessage());
            }

            Mono<MaestroResponse> responseMono = maestroWebClient
                    .post()
                    .uri("/process/execute")
                    .header("Authorization", "Bearer " + token)
                    .header("X-Tenant-PID", tenantPid)
                    .header("Content-Type", "application/json")
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(MaestroResponse.class);

            MaestroResponse response = responseMono.block();

            long durationMs = System.currentTimeMillis() - startTime;

            if (response == null) {
                throw new IllegalStateException("Maestro retornou resposta null");
            }

            // Adicionar duração calculada pelo exp-robot
            response.setDurationMs(durationMs);

            log.info("=== RESPOSTA DO MAESTRO ===");
            log.info("statusCode: {}", response.getStatusCode());
            log.info("status: {}", response.getStatus());
            log.info("processInstance: {}", response.getProcessInstance());
            log.info("eventType: {}", response.getEventType());
            log.info("durationMs: {}", durationMs);

            if (response.getError() != null) {
                log.error("Maestro retornou erro: {}", response.getError());
                log.error("Detalhes: {}", response.getDetails());
            }

            if (response.getData() != null) {
                log.debug("response.data: {}", response.getData());
            }

            if (response.getLastTaskResponse() != null) {
                log.debug("response.lastTaskResponse: {}", response.getLastTaskResponse());
            }

            return response;

        } catch (Exception e) {
            long durationMs = System.currentTimeMillis() - startTime;
            log.error("=== ERRO AO EXECUTAR COMANDO NO MAESTRO ===");
            log.error("toElement: {}", request.getToElement());
            log.error("processInstance: {}", request.getProcessInstance());
            log.error("tenantPid: {}", tenantPid);
            log.error("durationMs: {}", durationMs);
            log.error("Erro: {}", e.getMessage(), e);

            throw new IllegalStateException(
                    String.format("Erro ao executar comando no Maestro: %s. " +
                            "toElement=%s, processInstance=%s, tenantPid=%s",
                            e.getMessage(), request.getToElement(), request.getProcessInstance(), tenantPid),
                    e
            );
        }
    }

    /**
     * Verifica se Maestro está disponível (health check).
     *
     * @return true se Maestro responder, false caso contrário
     */
    public boolean isAvailable() {
        try {
            log.debug("Verificando disponibilidade do Maestro...");

            Mono<String> responseMono = maestroWebClient
                    .get()
                    .uri("/actuator/health")
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(Duration.ofSeconds(5));

            String response = responseMono.block();

            boolean available = response != null && response.contains("UP");
            log.info("Maestro disponível: {}", available);
            return available;

        } catch (Exception e) {
            log.warn("Maestro não disponível: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Retorna token de autenticação atual.
     *
     * @return Token JWT
     * @throws IllegalStateException se usuário não autenticado
     */
    private String getCurrentToken() {
        if (!authService.isAuthenticated()) {
            throw new IllegalStateException(
                    "Usuário não autenticado. Faça login primeiro usando POST /auth/login");
        }
        return authService.getCurrentToken();
    }

    /**
     * Remove campo "_isReference" recursivamente de TODOS os níveis do Map.
     *
     * CRÍTICO: Este método garante que "_isReference" NUNCA chegue ao Maestro,
     * independentemente do fluxo (CommandExecutor, MaestroWorkflowExecutor, etc.).
     *
     * @param map Map a ser limpo (modificado in-place)
     */
    @SuppressWarnings("unchecked")
    private void removeIsReferenceRecursively(Map<String, Object> map) {
        if (map == null) {
            return;
        }

        // Remover "_isReference" do nível atual
        map.remove("_isReference");

        // Processar recursivamente todos os valores
        for (Object value : map.values()) {
            if (value instanceof Map) {
                // Valor é um Map aninhado → chamar recursivamente
                removeIsReferenceRecursively((Map<String, Object>) value);
            } else if (value instanceof List) {
                // Valor é uma List → processar cada elemento
                List<?> list = (List<?>) value;
                for (Object item : list) {
                    if (item instanceof Map) {
                        removeIsReferenceRecursively((Map<String, Object>) item);
                    }
                }
            }
        }
    }

    /**
     * Serializa MaestroRequest para JSON (útil para debug).
     *
     * @param request MaestroRequest
     * @return JSON string
     */
    public String toJson(MaestroRequest request) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(request);
        } catch (Exception e) {
            log.error("Erro ao serializar MaestroRequest: {}", e.getMessage(), e);
            return request.toString();
        }
    }

    /**
     * Serializa MaestroResponse para JSON (útil para debug).
     *
     * @param response MaestroResponse
     * @return JSON string
     */
    public String toJson(MaestroResponse response) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(response);
        } catch (Exception e) {
            log.error("Erro ao serializar MaestroResponse: {}", e.getMessage(), e);
            return response.toString();
        }
    }
}
