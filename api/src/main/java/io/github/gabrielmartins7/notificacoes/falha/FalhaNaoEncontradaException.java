package io.github.gabrielmartins7.notificacoes.falha;

class FalhaNaoEncontradaException extends RuntimeException {

	FalhaNaoEncontradaException(long id) {
		super("Nenhuma falha com o id " + id);
	}

}
