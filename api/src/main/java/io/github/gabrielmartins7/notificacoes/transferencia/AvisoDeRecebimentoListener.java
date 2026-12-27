package io.github.gabrielmartins7.notificacoes.transferencia;

import io.github.gabrielmartins7.notificacoes.aviso.AvisoClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Pega da fila cada transferência feita e avisa quem recebeu.
 *
 * <p>É a entrada do serviço, como um Controller, mas quem chama é o RabbitMQ, e não o navegador.
 */
@Component
class AvisoDeRecebimentoListener {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoDeRecebimentoListener.class);

	private final AvisoClient avisoClient;

	AvisoDeRecebimentoListener(AvisoClient avisoClient) {
		this.avisoClient = avisoClient;
	}

	/**
	 * O <b>ack</b> ("ok, terminei") é o que tira a mensagem da fila. O Spring o envia quando este método termina sem
	 * erro:
	 * <pre>
	 * RabbitMQ entrega a mensagem    ela continua guardada, marcada como "em andamento" (Unacked)
	 * o método termina               o Spring manda o ack, e só aí ela é apagada
	 * o serviço cai no meio          o ack nunca chega, e ela VOLTA para a fila
	 * </pre>
	 * Por isso a queda não perde nada. O preço: se ele cair depois de avisar e antes do ack, a mensagem vem de novo,
	 * e a pessoa é avisada duas vezes. É a entrega "pelo menos uma vez", e a etapa 6 cuida disso.
	 *
	 * <p><b>Limite conhecido:</b> depois de 4 tentativas, o aviso é descartado. Deixar a exceção subir não resolve:
	 * o RabbitMQ devolveria a mensagem na mesma hora, sem pausa, para sempre. A saída é a fila de erros, na etapa 5.
	 */
	@RabbitListener(queues = FilaConfig.FILA)
	public void aoReceber(TransferenciaFeitaEvent evento) {
		LOG.info("Transferência {} recebida da fila: R$ {} para o usuário {}", evento.transferenciaId(),
				evento.valor(), evento.recebedorId());
		try {
			avisoClient.avisar();
			LOG.info("Aviso da transferência {} enviado", evento.transferenciaId());
		}
		catch (RestClientException erro) {
			LOG.warn("Aviso da transferência {} descartado depois de 4 tentativas: {}", evento.transferenciaId(),
					erro.getMessage());
		}
	}

}
