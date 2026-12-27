package io.github.gabrielmartins7.notificacoes.kafka;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.function.Consumer;

import io.github.gabrielmartins7.notificacoes.transferencia.FalhaNoAvisoHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;

import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.retrytopic.DeadLetterPublishingRecovererFactory;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationSupport;
import org.springframework.kafka.retrytopic.RetryTopicHeaders;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Carimba a mensagem que falhou com o motivo, a hora e a rodada, com os mesmos nomes usados no RabbitMQ.
 *
 * <p>Estende uma classe do Spring porque é assim que ele deixa ajustar as retentativas do Kafka por dentro.
 *
 * <p>{@code @EnableScheduling} liga o relógio do Spring. Sem ele, nada acordaria o tópico de espera depois dos 30 s, e o
 * serviço nem liga.
 */
@Configuration
@EnableScheduling
class MotivoDaFalhaConfig extends RetryTopicConfigurationSupport {

	private final Clock clock;

	MotivoDaFalhaConfig(Clock clock) {
		this.clock = clock;
	}

	@Override
	protected Consumer<DeadLetterPublishingRecovererFactory> configureDeadLetterPublishingContainerFactory() {
		// "add", e não "set": os carimbos do próprio Spring, como a hora de tentar de novo, continuam lá.
		return fabrica -> fabrica
			.setDeadLetterPublishingRecovererCustomizer(copiador -> copiador.addHeadersFunction(this::carimbos));
	}

	private Headers carimbos(ConsumerRecord<?, ?> mensagem, Exception erro) {
		// O contador do próprio Spring. Só existe a partir da segunda rodada.
		Header rodada = mensagem.headers().lastHeader(RetryTopicHeaders.DEFAULT_HEADER_ATTEMPTS);
		return new RecordHeaders()
			.add(FalhaNoAvisoHandler.MOTIVO, bytes(FalhaNoAvisoHandler.motivo(erro)))
			.add(FalhaNoAvisoHandler.FALHOU_EM, bytes(clock.instant().toString()))
			.add(FalhaNoAvisoHandler.RODADA,
					bytes(rodada == null ? "1" : Integer.toString(new BigInteger(rodada.value()).intValue())));
	}

	private static byte[] bytes(String texto) {
		return texto.getBytes(StandardCharsets.UTF_8);
	}

}
