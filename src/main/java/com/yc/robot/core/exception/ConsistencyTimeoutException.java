package com.yc.robot.core.exception;

/**
 * Exceção lançada quando timeout é excedido aguardando consistência eventual
 * entre write model (persistence-crs) e read model (persistence-q).
 *
 * Indica que o agregado foi persistido no write model mas a projeção no read model
 * não sincronizou dentro do tempo limite configurado.
 */
public class ConsistencyTimeoutException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ConsistencyTimeoutException(String message) {
		super(message);
	}

	public ConsistencyTimeoutException(String message, Throwable cause) {
		super(message, cause);
	}
}
