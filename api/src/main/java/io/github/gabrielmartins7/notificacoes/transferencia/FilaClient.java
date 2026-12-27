package io.github.gabrielmartins7.notificacoes.transferencia;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/** Põe uma mensagem numa fila e só diz "sim" com a certeza de que ela está lá. */
@Component
public class FilaClient {

	private final RabbitTemplate rabbitTemplate;

	private final FilaProperties filaProperties;

	FilaClient(RabbitTemplate rabbitTemplate, FilaProperties filaProperties) {
		this.rabbitTemplate = rabbitTemplate;
		this.filaProperties = filaProperties;
	}

	/**
	 * Os mesmos dois "sim" do publicador da carteira: o RabbitMQ guardou, e a fila existe.
	 *
	 * @return {@code false} = não há certeza. A mensagem PODE ter sido guardada, e a confirmação ter se perdido
	 */
	public boolean enviar(Message mensagem, String fila) {
		CorrelationData etiqueta = new CorrelationData();
		try {
			// Exchange "" (vazio) = direto para a fila com este nome, sem passar por regra nenhuma.
			rabbitTemplate.send("", fila, mensagem, etiqueta);
			boolean ack = etiqueta.getFuture()
				.get(filaProperties.tempoParaConfirmar().toMillis(), TimeUnit.MILLISECONDS)
				.ack();
			return ack && etiqueta.getReturned() == null;
		}
		catch (AmqpException | ExecutionException | TimeoutException semResposta) {
			return false;
		}
		catch (InterruptedException desligando) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

}
