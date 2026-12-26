package io.github.gabrielmartins7.notificacoes.transferencia;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * As peças do RabbitMQ. O Spring as cria no servidor ao conectar, se ainda não existirem.
 * <pre>
 *                routing key                       binding
 *  carteira ──"transferencia.feita"──> EXCHANGE ──────────────> FILA ──> AvisoDeRecebimentoListener
 *                                      carteira.eventos         notificacoes.transferencia-feita
 * </pre>
 *
 * <p>Como nos Correios: quem envia não escolhe a caixa de correio, só escreve o endereço (routing key). O
 * <b>exchange</b> é a agência, que lê o endereço. O <b>binding</b> é a regra: "o que tem este endereço vai para
 * esta caixa". A <b>fila</b> é a caixa, onde a mensagem espera.
 */
@Configuration
class FilaConfig {

	static final String EXCHANGE = "carteira.eventos";

	static final String FILA = "notificacoes.transferencia-feita";

	static final String TRANSFERENCIA_FEITA = "transferencia.feita";

	/**
	 * "Topic" permite curingas na regra. Exemplo: um serviço de auditoria poderia ligar a fila dele a
	 * {@code transferencia.*} e receber as feitas, as recusadas e as devolvidas.
	 */
	@Bean
	TopicExchange carteiraExchange() {
		return new TopicExchange(EXCHANGE);
	}

	/**
	 * {@code durable}: a fila continua existindo se o RabbitMQ reiniciar.
	 *
	 * <p>{@code quorum}: o tipo recomendado para o que não pode se perder. Sempre grava em disco e, com três
	 * servidores, mantém uma cópia em cada um. Aqui há um só, então ainda não temos as cópias. Escolhemos já
	 * porque o tipo NÃO muda depois: seria preciso criar outra fila e passar as mensagens.
	 */
	@Bean
	Queue transferenciaFeitaFila() {
		return QueueBuilder.durable(FILA).quorum().build();
	}

	/** Sem esta regra, o exchange não saberia para onde mandar e DESCARTARIA a mensagem, sem erro nenhum. */
	@Bean
	Binding transferenciaFeitaBinding(Queue transferenciaFeitaFila, TopicExchange carteiraExchange) {
		return BindingBuilder.bind(transferenciaFeitaFila).to(carteiraExchange).with(TRANSFERENCIA_FEITA);
	}

	/**
	 * Converte entre objeto Java e JSON. O padrão do Spring é o formato binário do Java, que só outro programa Java
	 * com as mesmas classes leria. JSON qualquer linguagem lê, e você também, no painel.
	 */
	@Bean
	MessageConverter jsonMessageConverter() {
		return new JacksonJsonMessageConverter();
	}

}
