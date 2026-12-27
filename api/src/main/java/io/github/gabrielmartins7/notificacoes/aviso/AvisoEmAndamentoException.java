package io.github.gabrielmartins7.notificacoes.aviso;

import java.util.UUID;

/**
 * Outra cópia da mesma mensagem está sendo tratada agora. Não dá para ignorar esta: se a outra cair no meio, esta é a
 * única que sobra. Ela vai para a fila de espera e, quando voltar, já saberemos como a outra terminou.
 */
public class AvisoEmAndamentoException extends RuntimeException {

	AvisoEmAndamentoException(UUID eventoId) {
		super("o evento " + eventoId + " está sendo avisado por outro consumidor");
	}

}
