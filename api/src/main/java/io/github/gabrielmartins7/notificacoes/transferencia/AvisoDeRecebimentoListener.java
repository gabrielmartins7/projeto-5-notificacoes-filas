package io.github.gabrielmartins7.notificacoes.transferencia;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Pega da fila cada transferência feita. Por enquanto só escreve no log; o aviso de verdade chega na etapa 4.
 *
 * <p>É a entrada do serviço, como um Controller, mas quem chama é o RabbitMQ, e não o navegador.
 */
@Component
class AvisoDeRecebimentoListener {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoDeRecebimentoListener.class);

	/**
	 * O <b>ack</b> ("ok, terminei") é o que tira a mensagem da fila. O Spring o envia quando este método termina sem
	 * erro:
	 * <pre>
	 * RabbitMQ entrega a mensagem    ela continua guardada, marcada como "em andamento" (Unacked)
	 * o método termina               o Spring manda o ack, e só aí ela é apagada
	 * o serviço cai no meio          o ack nunca chega, e ela VOLTA para a fila
	 * </pre>
	 * Por isso nada se perde. O preço: se ele cair depois de avisar e antes do ack, a mensagem vem de novo, e a
	 * pessoa seria avisada duas vezes. É a entrega "pelo menos uma vez", e a etapa 6 cuida disso.
	 */
	@RabbitListener(queues = FilaConfig.FILA)
	public void aoReceber(TransferenciaFeitaEvent evento) {
		LOG.info("Transferência {} recebida da fila: R$ {} para o usuário {}", evento.transferenciaId(),
				evento.valor(), evento.recebedorId());
	}

}
