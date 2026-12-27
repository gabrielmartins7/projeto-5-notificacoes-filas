package io.github.gabrielmartins7.notificacoes.falha;

class FalhaJaReprocessadaException extends RuntimeException {

	FalhaJaReprocessadaException(long id) {
		super("A falha " + id + " já foi reprocessada");
	}

}
