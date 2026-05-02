package com.yc.robot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

@Data
@ConfigurationProperties(prefix = "robot")
public class ApplicationProperties {

	private PersistenceCrs persistenceCrs = new PersistenceCrs();
	private PersistenceQ persistenceQ = new PersistenceQ();
	private Maestro maestro = new Maestro();
	private Auth auth = new Auth();
	private EcomAtendimento ecomAtendimento = new EcomAtendimento();
	private EcomAtendimentoProjection ecomAtendimentoProjection = new EcomAtendimentoProjection();
	private EcomSuporte ecomSuporte = new EcomSuporte();

	private String dataDir;

	@Data
	public static class PersistenceCrs {
		private String baseUrl;
		private int timeout;
	}

	@Data
	public static class PersistenceQ {
		private String baseUrl;
		private int timeout;
	}

	@Data
	public static class Maestro {
		private String baseUrl;
		private int timeout;
		private Polling polling = new Polling();

		@Data
		public static class Polling {
			private int initialDelayMs = 500;
			private int maxDelayMs = 5000;
			private double backoffMultiplier = 2.0;
			private int maxAttempts = 20;
		}
	}

	@Data
	public static class Auth {
		private String baseUrl;
		private String token;
		private String forgerCredential;
		private int timeout;
	}

	@Data
	public static class EcomAtendimento {
		private String baseUrl;
		private int timeout;
		private boolean enabled = false;
	}

	@Data
	public static class EcomAtendimentoProjection {
		private String baseUrl;
		private int timeout;
		private boolean enabled = false;
	}

	@Data
	public static class EcomSuporte {
		private String baseUrl;
		private int timeout = 10000;
	}
}
