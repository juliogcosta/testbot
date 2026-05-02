package com.yc.robot.adapter.inbound.rest;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yc.robot.core.service.AuthService;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Controller REST para autenticação de usuários.
 *
 * Endpoints:
 * - POST /auth/login - Autentica usuário e armazena token em memória
 * - POST /auth/logout - Remove token da memória
 * - GET /auth/status - Verifica se há usuário autenticado
 *
 * Exemplo de uso:
 *
 * 1. Login:
 * POST /auth/login
 * {
 *   "username": "emerson",
 *   "password": "1q2w3e4rT%6y"
 * }
 *
 * 2. Executar comandos (token usado automaticamente):
 * POST /commands/solicitar
 * {
 *   "virtualId": 1,
 *   "tenantId": "...",
 *   "mode": "auto"
 * }
 *
 * 3. Logout:
 * POST /auth/logout
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

	private final AuthService authService;

	/**
	 * Autentica usuário e armazena token em memória.
	 *
	 * POST /auth/login
	 * Content-Type: application/json (OBRIGATÓRIO)
	 * Body: {"username": "emerson", "password": "1q2w3e4rT%6y"}
	 *
	 * @param request DTO com username e password
	 * @return Dados da autenticação (accessToken, username, roles, etc.)
	 */
	@PostMapping(value = "/login", consumes = "application/json", produces = "application/json")
	public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request) {
		log.info("POST /auth/login: username={}", request.getUsername());

		try {
			// Validar request
			if (request.getUsername() == null || request.getUsername().isBlank()) {
				Map<String, Object> response = new HashMap<>();
				response.put("status", "ERROR");
				response.put("message", "Campo 'username' é obrigatório");
				return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
			}

			if (request.getPassword() == null || request.getPassword().isBlank()) {
				Map<String, Object> response = new HashMap<>();
				response.put("status", "ERROR");
				response.put("message", "Campo 'password' é obrigatório");
				return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
			}

			// Autenticar via AuthService
			Map<String, Object> authData = authService.login(request.getUsername(), request.getPassword());

			// Construir resposta
			Map<String, Object> response = new HashMap<>();
			response.put("status", "AUTHENTICATED");
			response.put("message", "Usuário autenticado com sucesso. Token armazenado em memória.");
			response.put("accessToken", authData.get("accessToken"));
			response.put("username", authData.get("username"));
			response.put("roles", authData.get("roles"));
			response.put("tokenType", authData.get("tokenType"));

			log.info("Login bem-sucedido: username={}", request.getUsername());
			return ResponseEntity.ok(response);

		} catch (IllegalStateException e) {
			log.error("Erro ao autenticar usuário '{}': {}", request.getUsername(), e.getMessage());

			Map<String, Object> response = new HashMap<>();
			response.put("status", "ERROR");
			response.put("message", "Falha na autenticação: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);

		} catch (Exception e) {
			log.error("Erro inesperado ao autenticar usuário '{}': {}", request.getUsername(), e.getMessage(), e);

			Map<String, Object> response = new HashMap<>();
			response.put("status", "ERROR");
			response.put("message", "Erro interno: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Remove token da memória (logout).
	 *
	 * POST /auth/logout
	 *
	 * @return Mensagem de confirmação
	 */
	@PostMapping(value = "/logout", produces = "application/json")
	public ResponseEntity<Map<String, Object>> logout() {
		log.info("POST /auth/logout");

		try {
			String previousUsername = authService.getCurrentUsername();
			authService.logout();

			Map<String, Object> response = new HashMap<>();
			response.put("status", "LOGGED_OUT");
			response.put("message", "Token removido da memória");

			if (previousUsername != null) {
				response.put("previousUsername", previousUsername);
				log.info("Logout realizado: username={}", previousUsername);
			} else {
				log.debug("Logout chamado mas não havia usuário autenticado");
			}

			return ResponseEntity.ok(response);

		} catch (Exception e) {
			log.error("Erro ao fazer logout: {}", e.getMessage(), e);

			Map<String, Object> response = new HashMap<>();
			response.put("status", "ERROR");
			response.put("message", "Erro ao fazer logout: " + e.getMessage());

			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
		}
	}

	/**
	 * Verifica se há usuário autenticado.
	 *
	 * GET /auth/status
	 *
	 * @return Status da autenticação (authenticated, username, roles)
	 */
	@GetMapping(value = "/status", produces = "application/json")
	public ResponseEntity<Map<String, Object>> getStatus() {
		log.debug("GET /auth/status");

		Map<String, Object> response = new HashMap<>();
		response.put("authenticated", authService.isAuthenticated());

		if (authService.isAuthenticated()) {
			response.put("username", authService.getCurrentUsername());
			response.put("roles", authService.getCurrentRoles());
		}

		return ResponseEntity.ok(response);
	}

	// ==================== DTOs ====================

	/**
	 * DTO para requisição de login.
	 */
	@Data
	public static class LoginRequest {
		private String username;
		private String password;
	}
}
