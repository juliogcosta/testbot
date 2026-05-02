package com.yc.robot.adapter.inbound.rest;

import com.yc.robot.core.domain.maestro.MaestroWorkflowMapping;
import com.yc.robot.core.repository.MaestroWorkflowMappingRepository;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Controller REST para gerenciar mapeamentos Maestro (BPMN).
 *
 * Endpoints:
 * - POST /maestro/mappings/load - Carrega mapeamento do arquivo JSON
 * - GET /maestro/mappings/info - Informações sobre mapeamento carregado
 * - GET /maestro/mappings - Lista todos os mapeamentos carregados
 * - GET /maestro/mappings/available - Lista todos os arquivos de mapeamento disponíveis
 * - GET /maestro/mappings/{commandName} - Consulta toElement de um comando específico
 * - DELETE /maestro/mappings/{tenantPid} - Remove mapeamento da memória
 *
 * IMPORTANTE: Mapeamentos NÃO são carregados automaticamente no startup.
 * Use POST /maestro/mappings/load para carregar mapeamentos explicitamente.
 */
@Slf4j
@RestController
@RequestMapping("/maestro/mappings")
@RequiredArgsConstructor
public class MaestroMappingController {

    private final MaestroWorkflowMappingRepository mappingRepository;

    /**
     * Carrega mapeamento Maestro do arquivo JSON.
     *
     * POST /maestro/mappings/load
     * Body: {"tenantPid": "42f6145z-231y-4af3-9513-4ea11545fe6k"}
     *
     * Arquivo esperado: ./data/maestro-workflow-mappings-{tenantPid}.json
     *
     * @param request DTO com tenantPid
     * @return Info sobre mapeamento carregado
     */
    @PostMapping("/load")
    public ResponseEntity<Map<String, Object>> loadMapping(@RequestBody LoadMappingRequest request) {
        log.info("POST /maestro/mappings/load: tenantPid={}", request.getTenantPid());

        try {
            MaestroWorkflowMapping mapping = mappingRepository.load(request.getTenantPid());

            Map<String, Object> response = new HashMap<>();
            // Filtrar apenas elementos com run=true
            List<String> activeCommands = mapping.getElements().stream()
                    .filter(e -> Boolean.TRUE.equals(e.getRun()))
                    .map(e -> e.getCommandName())
                    .toList();

            response.put("status", "LOADED");
            response.put("message", "Mapeamento Maestro carregado com sucesso");
            response.put("tenantPid", mapping.getTenantPid());
            response.put("tenantId", mapping.getTenantId());
            response.put("boundedContext", mapping.getBoundedContext());
            response.put("aggregateName", mapping.getAggregateName());
            response.put("version", mapping.getVersion());
            response.put("totalCommands", activeCommands.size());
            response.put("totalElements", mapping.getElements().size());
            response.put("commands", activeCommands);

            log.info("Mapeamento Maestro carregado: tenantPid={}, commands={}",
                    mapping.getTenantPid(), response.get("totalCommands"));

            return ResponseEntity.ok(response);

        } catch (java.io.IOException e) {
            log.error("Erro ao carregar mapeamento Maestro: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("status", "ERROR");
            response.put("message", "Arquivo de mapeamento não encontrado: " + e.getMessage());
            response.put("hint", "Arquivo esperado: ./data/maestro-workflow-mappings-" +
                    request.getTenantPid() + ".json");

            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);

        } catch (IllegalStateException e) {
            log.error("Mapeamento Maestro inválido: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("status", "ERROR");
            response.put("message", "Mapeamento inválido: " + e.getMessage());

            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);

        } catch (Exception e) {
            log.error("Erro inesperado ao carregar mapeamento: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("status", "ERROR");
            response.put("message", "Erro inesperado: " + e.getMessage());

            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /**
     * Retorna informações sobre mapeamento carregado de um tenantPid específico.
     *
     * GET /maestro/mappings/info?tenantPid={tenantPid}
     *
     * @param tenantPid Tenant PID
     * @return Informações detalhadas do mapeamento
     */
    @GetMapping("/info")
    public ResponseEntity<Map<String, Object>> getMappingInfo(
            @RequestParam(required = false) String tenantPid) {

        log.debug("GET /maestro/mappings/info?tenantPid={}", tenantPid);

        try {
            Map<String, Object> response = new HashMap<>();

            if (tenantPid == null || tenantPid.isBlank()) {
                // Listar TODOS os mapeamentos carregados
                List<String> loadedTenantPids = mappingRepository.listLoadedTenantPids();

                if (loadedTenantPids.isEmpty()) {
                    response.put("loaded", false);
                    response.put("message", "Nenhum mapeamento Maestro carregado. " +
                            "Use POST /maestro/mappings/load para carregar.");
                    return ResponseEntity.ok(response);
                }

                response.put("loaded", true);
                response.put("totalMappings", loadedTenantPids.size());
                response.put("tenantPids", loadedTenantPids);

                return ResponseEntity.ok(response);

            } else {
                // Buscar mapeamento específico
                MaestroWorkflowMapping mapping = mappingRepository.findByTenantPid(tenantPid);

                if (mapping == null) {
                    response.put("loaded", false);
                    response.put("tenantPid", tenantPid);
                    response.put("message", "Mapeamento não carregado para tenantPid: " + tenantPid);
                    response.put("hint", "Use POST /maestro/mappings/load para carregar");
                    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
                }

                response.put("loaded", true);
                response.put("tenantPid", mapping.getTenantPid());
                response.put("tenantId", mapping.getTenantId());
                response.put("boundedContext", mapping.getBoundedContext());
                response.put("aggregateName", mapping.getAggregateName());
                response.put("version", mapping.getVersion());
                response.put("createdAt", mapping.getCreatedAt());
                response.put("totalCommands", mapping.getElements().size());

                // Listar comandos com seus toElements
                Map<String, String> commandToElementMap = new HashMap<>();
                mapping.getElements().forEach(e ->
                        commandToElementMap.put(e.getCommandName(), e.getToElement())
                );
                response.put("commandMappings", commandToElementMap);

                return ResponseEntity.ok(response);
            }

        } catch (Exception e) {
            log.error("Erro ao consultar info de mapeamento: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("error", e.getMessage());

            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /**
     * Lista todos os mapeamentos carregados em memória.
     *
     * GET /maestro/mappings
     *
     * @return Lista de tenantPids com mapeamentos carregados
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> listLoadedMappings() {
        log.debug("GET /maestro/mappings");

        try {
            List<String> loadedTenantPids = mappingRepository.listLoadedTenantPids();

            Map<String, Object> response = new HashMap<>();
            response.put("totalMappings", loadedTenantPids.size());
            response.put("tenantPids", loadedTenantPids);

            if (loadedTenantPids.isEmpty()) {
                response.put("message", "Nenhum mapeamento Maestro carregado. " +
                        "Use POST /maestro/mappings/load para carregar.");
            }

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("Erro ao listar mapeamentos: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("error", e.getMessage());

            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /**
     * Lista todos os arquivos de mapeamento disponíveis no disco.
     *
     * GET /maestro/mappings/available
     *
     * @return Lista de tenantPids com arquivos disponíveis
     */
    @GetMapping("/available")
    public ResponseEntity<Map<String, Object>> listAvailableMappings() {
        log.debug("GET /maestro/mappings/available");

        try {
            List<String> availableTenantPids = mappingRepository.listAvailableTenantPids();
            List<String> loadedTenantPids = mappingRepository.listLoadedTenantPids();

            Map<String, Object> response = new HashMap<>();
            response.put("totalAvailable", availableTenantPids.size());
            response.put("totalLoaded", loadedTenantPids.size());
            response.put("availableTenantPids", availableTenantPids);
            response.put("loadedTenantPids", loadedTenantPids);

            if (availableTenantPids.isEmpty()) {
                response.put("message", "Nenhum arquivo de mapeamento encontrado em ./data/");
                response.put("hint", "Crie arquivo: ./data/maestro-workflow-mappings-{tenantPid}.json");
            }

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("Erro ao listar mapeamentos disponíveis: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("error", e.getMessage());

            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /**
     * Consulta toElement de um comando específico.
     *
     * GET /maestro/mappings/{commandName}?tenantPid={tenantPid}
     *
     * @param commandName Nome do comando (ex: "solicitar", "ajustar")
     * @param tenantPid Tenant PID
     * @return toElement do comando
     */
    @GetMapping("/{commandName}")
    public ResponseEntity<Map<String, Object>> getCommandMapping(
            @PathVariable String commandName,
            @RequestParam String tenantPid) {

        log.debug("GET /maestro/mappings/{}?tenantPid={}", commandName, tenantPid);

        try {
            MaestroWorkflowMapping mapping = mappingRepository.findByTenantPid(tenantPid);

            if (mapping == null) {
                Map<String, Object> response = new HashMap<>();
                response.put("error", "Mapeamento não carregado para tenantPid: " + tenantPid);
                response.put("hint", "Use POST /maestro/mappings/load para carregar");
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
            }

            var element = mapping.getElements().stream()
                    .filter(e -> e.getCommandName().equals(commandName))
                    .findFirst()
                    .orElse(null);

            if (element == null) {
                Map<String, Object> response = new HashMap<>();
                response.put("error", "Comando não encontrado: " + commandName);
                response.put("availableCommands", mapping.getElements().stream()
                        .map(e -> e.getCommandName())
                        .toList());
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
            }

            Map<String, Object> response = new HashMap<>();
            response.put("commandName", element.getCommandName());
            response.put("toElement", element.getToElement());
            response.put("pool", element.getPool());
            response.put("lane", element.getLane());
            response.put("type", element.getType());
            response.put("elementId", element.getElementId());
            response.put("elementName", element.getElementName());

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("Erro ao consultar mapeamento de comando: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("error", e.getMessage());

            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /**
     * Remove mapeamento da memória (não deleta arquivo).
     *
     * DELETE /maestro/mappings/{tenantPid}
     *
     * @param tenantPid Tenant PID
     * @return Mensagem de confirmação
     */
    @DeleteMapping("/{tenantPid}")
    public ResponseEntity<Map<String, Object>> unloadMapping(@PathVariable String tenantPid) {
        log.info("DELETE /maestro/mappings/{}", tenantPid);

        try {
            mappingRepository.unload(tenantPid);

            Map<String, Object> response = new HashMap<>();
            response.put("status", "UNLOADED");
            response.put("message", "Mapeamento removido da memória: " + tenantPid);
            response.put("tenantPid", tenantPid);

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("Erro ao remover mapeamento: {}", e.getMessage(), e);

            Map<String, Object> response = new HashMap<>();
            response.put("error", e.getMessage());

            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    // ==================== DTOs ====================

    /**
     * DTO para requisição de carregamento de mapeamento Maestro.
     */
    @Data
    public static class LoadMappingRequest {
        private String tenantPid;
    }
}
