package com.yc.robot.core.service;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Service;

import com.yc.robot.adapter.outbound.auth.AuthClient;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Serviço de autenticação e gerenciamento de token JWT.
 *
 * Funcionalidades:
 * - Autentica usuário via AuthClient
 * - Armazena token JWT em memória (thread-safe)
 * - Fornece token atual para uso em requisições
 * - Permite logout (limpa token da memória)
 *
 * IMPORTANTE:
 * - Token é armazenado em memória (não persiste após restart)
 * - Thread-safe: usa AtomicReference
 * - Suporta apenas 1 usuário autenticado por vez (stateful)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

	private final AuthClient authClient;

	// Token JWT atual (thread-safe)
	private final AtomicReference<String> currentToken = new AtomicReference<>(null);

	// Dados completos da autenticação (username, roles, etc.)
	private final AtomicReference<Map<String, Object>> currentAuthData = new AtomicReference<>(null);

	/**
	 * Autentica usuário e armazena token em memória.
	 *
	 * @param username Nome de usuário
	 * @param password Senha
	 * @return Dados completos da autenticação (accessToken, username, roles, etc.)
	 * @throws IllegalStateException se autenticação falhar
	 */
	public Map<String, Object> login(String username, String password) {
		log.info("Iniciando login para usuário: {}", username);

		// Autenticar via AuthClient
		Map<String, Object> authData = authClient.signIn(username, password);

		// Extrair e armazenar token
		String accessToken = authData.get("accessToken").toString();
		currentToken.set(accessToken);
		currentAuthData.set(authData);

		log.info("Token armazenado em memória. Usuário autenticado: {}", username);
		return authData;
	}

	/**
	 * Remove token da memória (logout).
	 */
	public void logout() {
		String previousToken = currentToken.getAndSet(null);
		currentAuthData.set(null);

		if (previousToken != null) {
			log.info("Token removido da memória (logout realizado)");
		} else {
			log.debug("Logout chamado mas não havia token armazenado");
		}
	}

	/**
	 * Retorna token JWT atual (ou null se não autenticado).
	 *
	 * @return accessToken JWT ou null
	 */
	public String getCurrentToken() {
		return currentToken.get();
	}

	/**
	 * Retorna dados completos da autenticação atual.
	 *
	 * @return Map com dados de autenticação ou null se não autenticado
	 */
	public Map<String, Object> getCurrentAuthData() {
		return currentAuthData.get();
	}

	/**
	 * Verifica se há um usuário autenticado.
	 *
	 * @return true se há token válido em memória
	 */
	public boolean isAuthenticated() {
		return currentToken.get() != null;
	}

	/**
	 * Retorna username do usuário autenticado (ou null).
	 *
	 * @return username ou null
	 */
	public String getCurrentUsername() {
		Map<String, Object> authData = currentAuthData.get();
		if (authData == null) {
			return null;
		}
		Object username = authData.get("username");
		return username != null ? username.toString() : null;
	}

	/**
	 * Retorna roles do usuário autenticado (ou null).
	 *
	 * @return roles (lista) ou null
	 */
	@SuppressWarnings("unchecked")
	public Object getCurrentRoles() {
		Map<String, Object> authData = currentAuthData.get();
		if (authData == null) {
			return null;
		}
		return authData.get("roles");
	}
}
