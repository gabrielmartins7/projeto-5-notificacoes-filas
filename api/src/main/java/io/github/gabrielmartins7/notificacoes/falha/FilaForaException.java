package io.github.gabrielmartins7.notificacoes.falha;

/** O RabbitMQ não confirmou que guardou a mensagem. */
class FilaForaException extends RuntimeException {

	FilaForaException() {
		super("A fila não confirmou o recebimento. A falha continua pendente; tente de novo");
	}

}
