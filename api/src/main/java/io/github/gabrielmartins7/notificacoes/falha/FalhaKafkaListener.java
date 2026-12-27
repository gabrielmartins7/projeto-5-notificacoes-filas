package io.github.gabrielmartins7.notificacoes.falha;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.kafka.KafkaConfig;
import io.github.gabrielmartins7.notificacoes.transferencia.FalhaNoAvisoHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

/**
 * Leva cada mensagem do tópico de erros para a tabela {@code falha}, a mesma do RabbitMQ. O painel mostra as duas juntas.
 *
 * <p>Não tem {@code @KafkaListener}: quem o liga ao tópico é o {@code dltHandlerMethod}, no {@link KafkaConfig}.
 *
 * <p><b>E o reprocessar?</b> Manda para a fila do RabbitMQ, também as que vieram do Kafka. Devolver ao tópico entregaria
 * o evento de novo a TODOS os grupos, e o antifraude não tem nada com a nossa falha. A fila é só nossa.
 */
@Component
public class FalhaKafkaListener {

	private final GuardarFalhaService guardarFalhaService;

	FalhaKafkaListener(GuardarFalhaService guardarFalhaService) {
		this.guardarFalhaService = guardarFalhaService;
	}

	public void aoReceber(ConsumerRecord<String, byte[]> mensagem) throws InterruptedException {
		guardarFalhaService.guardar(new FalhaDomain(null, falhaId(mensagem), mensagem.value(), "application/json",
				texto(mensagem, KafkaConfig.EVENTO_ID), texto(mensagem, KafkaConfig.RASTREIO_ID),
				texto(mensagem, FalhaNoAvisoHandler.MOTIVO),
				Integer.parseInt(texto(mensagem, FalhaNoAvisoHandler.RODADA)),
				OffsetDateTime.parse(texto(mensagem, FalhaNoAvisoHandler.FALHOU_EM)), null, null));
	}

	/**
	 * Um número calculado a partir de onde a mensagem estava no começo: tópico, partição, offset e hora. A mesma posição dá
	 * sempre o mesmo número. Exemplo: alguém volta o grupo ao início para reler o tópico, e a mensagem quebrada falha de
	 * novo. O banco reconhece o número e não cria outra linha.
	 *
	 * <p>O Spring guarda estes headers na primeira falha e os mantém até aqui.
	 */
	private static UUID falhaId(ConsumerRecord<?, ?> mensagem) {
		ByteArrayOutputStream posicao = new ByteArrayOutputStream();
		for (String header : List.of(KafkaHeaders.ORIGINAL_TOPIC, KafkaHeaders.ORIGINAL_PARTITION,
				KafkaHeaders.ORIGINAL_OFFSET, KafkaHeaders.ORIGINAL_TIMESTAMP)) {
			posicao.writeBytes(mensagem.headers().lastHeader(header).value());
		}
		return UUID.nameUUIDFromBytes(posicao.toByteArray());
	}

	/** O PostgreSQL recusa o caractere zero. Sem trocá-lo, insistiríamos para sempre. */
	private static String texto(ConsumerRecord<?, ?> mensagem, String nome) {
		Header header = mensagem.headers().lastHeader(nome);
		return header == null ? null : new String(header.value(), StandardCharsets.UTF_8).replace('\0', '?');
	}

}
