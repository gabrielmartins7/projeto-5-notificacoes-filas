package io.github.gabrielmartins7.notificacoes.transferencia;

import java.time.Duration;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * As peças do RabbitMQ. O Spring as cria no servidor ao conectar, se ainda não existirem.
 * <pre>
 *                routing key                       binding
 *  carteira ──"transferencia.feita"──> EXCHANGE ──────────────> FILA ──> AvisoDeRecebimentoListener
 *                                      carteira.eventos         notificacoes.transferencia-feita
 *                                                                  ^                  │ falhou
 *                                                   venceu o tempo │                  v
 *                                                                  └── FILAS DE ESPERA (30 s, 5 min, 30 min)
 *                                                                                     │ falhou depois de todas
 *                                                                                     v
 *                                                                              FILA DE ERROS ──> tabela falha
 * </pre>
 *
 * <p>Como nos Correios: quem envia não escolhe a caixa de correio, só escreve o endereço (routing key). O
 * <b>exchange</b> é a agência, que lê o endereço. O <b>binding</b> é a regra: "o que tem este endereço vai para
 * esta caixa". A <b>fila</b> é a caixa, onde a mensagem espera.
 */
@Configuration
@EnableConfigurationProperties(FilaProperties.class)
public class FilaConfig {

	public static final String EXCHANGE = "carteira.eventos";

	public static final String FILA = "notificacoes.transferencia-feita";

	/** Daqui, o FalhaListener leva as mensagens para a tabela {@code falha}, onde dá para consultar. */
	public static final String ERROS = FILA + ".erros";

	public static final String TRANSFERENCIA_FEITA = "transferencia.feita";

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

	/** Exemplo: {@code notificacoes.transferencia-feita.espera-300s}. */
	static String filaDeEspera(Duration espera) {
		return FILA + ".espera-" + espera.toSeconds() + "s";
	}

	/**
	 * Uma "sala de espera" para cada tempo. Ninguém consome estas filas. O truque está em dois ajustes:
	 * <pre>
	 * ttl                    cada mensagem vence depois deste tempo
	 * deadLetter...          a que venceu é mandada para outro lugar: de volta à fila principal
	 * </pre>
	 *
	 * <p><b>Por que uma fila por tempo?</b> Só a PRIMEIRA da fila é olhada para vencer. Misturadas, uma de 30 minutos
	 * na frente seguraria uma de 30 segundos atrás dela.
	 *
	 * <p><b>Por que o tempo está no nome?</b> Os ajustes de uma fila não mudam depois de criada. Trocar 30 s por 60 s
	 * com o mesmo nome daria erro ao ligar. Com outro nome, nasce outra fila, e a antiga se esvazia sozinha.
	 *
	 * <p><b>Por que voltar direto à fila, e não ao exchange?</b> No exchange, TODOS os interessados receberiam de novo.
	 * O antifraude não tem culpa de o nosso aviso ter falhado.
	 *
	 * <p>{@code at-least-once}: ao passar a mensagem adiante, só apaga daqui depois de confirmar que chegou lá. O padrão
	 * é "no máximo uma vez", que pode perder. Ele exige {@code rejectPublish}: cheia, recusa em vez de apagar as antigas.
	 */
	@Bean
	Declarables filasDeEspera(FilaProperties filaProperties) {
		return new Declarables(filaProperties.esperas()
			.stream()
			.map(espera -> QueueBuilder.durable(filaDeEspera(espera))
				.quorum()
				.ttl(Math.toIntExact(espera.toMillis()))
				.deadLetterExchange("") // vazio = direto para a fila com o nome abaixo
				.deadLetterRoutingKey(FILA)
				.withArgument("x-dead-letter-strategy", "at-least-once")
				.overflow(QueueBuilder.Overflow.rejectPublish)
				.build())
			.toList());
	}

	/** A "fila de erros", ou DLQ (dead letter queue). A mensagem não vence: espera até ser gravada no banco. */
	@Bean
	Queue errosFila() {
		return QueueBuilder.durable(ERROS).quorum().build();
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
