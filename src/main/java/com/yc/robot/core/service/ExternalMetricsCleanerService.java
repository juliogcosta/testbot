package com.yc.robot.core.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Serviço para limpeza de arquivos de métricas HTTP de serviços externos.
 *
 * Limpa métricas antes de executar timelines para garantir dados isolados por execução.
 *
 * Comportamento baseado em robot.ecom-atendimento.enabled:
 * - false: Limpa arquivos do fluxo persistence-crs (maestro, persistence-crs, persistence-q)
 * - true: Limpa arquivos do fluxo ecom.atendimento (maestro, ecom.atendimento, ecom.atendimento.projection)
 */
@Slf4j
@Service
public class ExternalMetricsCleanerService {

	@Value("${robot.ecom-atendimento.enabled:false}")
	private boolean ecomAtendimentoEnabled;

	/**
	 * Limpa arquivos de métricas HTTP baseado na configuração.
	 *
	 * @throws IOException se houver erro ao limpar arquivos
	 */
	public void clearExternalMetrics() throws IOException {
		log.info("Iniciando limpeza de métricas externas: ecomAtendimentoEnabled={}", ecomAtendimentoEnabled);

		List<String> filesToClear = new ArrayList<>();

		filesToClear.add("/home/julio/Codes/YC/yc-platform-v3/maestro/data/http-metrics.json");
		
		if (ecomAtendimentoEnabled) {
			// Fluxo ecom.atendimento
			filesToClear.add("/home/julio/Codes/YC/yc-platform-v3/ecom.atendimento/data/ecom-atendimento-http-metrics.json");
			filesToClear.add("/home/julio/Codes/YC/yc-platform-v3/ecom.atendimento.projection/data/ecom-atendimento-projection-metrics.json");
			filesToClear.add("/home/julio/Codes/YC/yc-platform-v3/ecom.atendimento.projection/data/ecom-atendimento-projection-metrics.csv");
		} else {
			// Fluxo persistence-crs
			filesToClear.add("/home/julio/Codes/YC/yc-platform-v3/persistence-crs/data/persistence-crs-http-metrics.json");
			filesToClear.add("/home/julio/Codes/YC/yc-platform-v3/persistence-q/data/persistence-q-http-metrics.json");
		}

		int cleared = 0;
		int failed = 0;

		for (String relativePath : filesToClear) {
			try {
				Path filePath = Paths.get(relativePath).normalize();

				if (Files.exists(filePath)) {
					// Para arquivos JSON: escrever array vazio []
					// Para arquivos CSV: escrever string vazia
					String emptyContent = relativePath.endsWith(".csv") ? "" : "[]";

					Files.writeString(filePath, emptyContent);
					cleared++;
					log.info("✅ Arquivo limpo: {}", filePath);
				} else {
					log.warn("⚠️ Arquivo não encontrado (será ignorado): {}", filePath);
				}
			} catch (IOException e) {
				failed++;
				log.error("❌ Erro ao limpar arquivo: {}", relativePath, e);
				// Continua limpando outros arquivos
			}
		}

		log.info("Limpeza concluída: {} arquivos limpos, {} falhas", cleared, failed);

		if (failed > 0) {
			throw new IOException(String.format("Falha ao limpar %d arquivo(s) de métricas", failed));
		}
	}
}
