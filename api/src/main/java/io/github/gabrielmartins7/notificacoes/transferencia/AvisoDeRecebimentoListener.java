package io.github.gabrielmartins7.notificacoes.transferencia;

import io.github.gabrielmartins7.notificacoes.aviso.AvisoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Pega da fila cada transferência feita e avisa quem recebeu.
 *
 * <p>É a entrada do serviço, como um Controller, mas quem chama é o RabbitMQ, e não o navegador.
 */
@Component
class AvisoDeRecebimentoListener {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoDeRecebimentoListener.class);

	private final AvisoService avisoService;

	AvisoDeRecebimentoListener(AvisoService avisoService) {
		this.avisoService = avisoService;
	}

	/**
	 * O <b>ack</b> ("ok, terminei") é o que tira a mensagem da fila. O Spring o envia quando este método termina sem
	 * erro:
	 * <pre>
	 * RabbitMQ entrega a mensagem    ela continua guardada, marcada como "em andamento" (Unacked)
	 * o método termina               o Spring manda o ack, e só aí ela é apagada
	 * o serviço cai no meio          o ack nunca chega, e ela VOLTA para a fila
	 * </pre>
	 * Por isso a queda não perde nada. O preço: a mesma mensagem pode chegar mais de uma vez. É a entrega "pelo menos
	 * uma vez". Quem impede o segundo aviso é o {@link AvisoService}, que lembra dos eventos já avisados.
	 *
	 * <p><b>Sem try/catch, de propósito:</b> se o aviso falhar, a exceção sobe, e o {@link FalhaNoAvisoHandler} decide
	 * entre esperar e a fila de erros. Engolir a exceção aqui daria o ack e perderia o aviso.
	 */
	@RabbitListener(queues = FilaConfig.FILA)
	public void aoReceber(TransferenciaFeitaEvent evento) {
		// Só o id. O log é copiado, guardado por meses e lido por muita gente: não é lugar de valor nem de pessoa.
		LOG.info("Transferência {} recebida da fila", evento.transferenciaId());
		if (avisoService.avisarUmaVez(evento.eventoId(), evento.transferenciaId(), evento.recebedorId())) {
			LOG.info("Aviso da transferência {} enviado", evento.transferenciaId());
		}
		else { // termina sem erro: o ack sai, e a cópia é apagada da fila
			LOG.info("Transferência {} já tinha sido avisada. Mensagem repetida ignorada", evento.transferenciaId());
		}
	}

}
