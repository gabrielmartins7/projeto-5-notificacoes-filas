package io.github.gabrielmartins7.notificacoes.aviso;

/** O serviço externo entendeu o pedido e disse NÃO (4xx). Repetir o mesmo pedido daria a mesma resposta. */
public class AvisoRecusadoException extends RuntimeException {

	AvisoRecusadoException(String mensagem) {
		super(mensagem);
	}

}
