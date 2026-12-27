package io.github.gabrielmartins7.notificacoes.falha;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.AbstractMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class FalhaConfig {

	/**
	 * Entrega os bytes como vieram, sem tentar entender. É para o {@link FalhaListener}.
	 *
	 * <p><b>Por que é preciso, se ele pede a {@code Message} crua?</b> Porque o Spring passa toda mensagem pelo conversor
	 * ANTES de chamar o método, e o nosso padrão lê JSON. Com uma mensagem quebrada, daria erro sem o nosso código rodar:
	 * <pre>
	 * lê o JSON, erro, devolve à fila, lê de novo, erro...   20 vezes em menos de 1 segundo
	 * na 20ª devolução, o RabbitMQ APAGA a mensagem           justo a fila que existe para não perder
	 * </pre>
	 *
	 * <p>{@code defaultCandidate = false}: só usa quem pedir pelo nome. Todo o resto continua com o de JSON.
	 */
	@Bean(defaultCandidate = false)
	MessageConverter semConversao() {
		return new AbstractMessageConverter() {

			@Override
			public Object fromMessage(Message mensagem) {
				return mensagem.getBody();
			}

			@Override
			protected Message createMessage(Object objeto, MessageProperties envelope) {
				throw new UnsupportedOperationException("este conversor só recebe");
			}

		};
	}

}
