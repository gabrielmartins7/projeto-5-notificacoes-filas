package io.github.gabrielmartins7.notificacoes.vigia;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import io.github.gabrielmartins7.notificacoes.kafka.KafkaConfig;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** As medidas, com um RabbitMQ e um Kafka de verdade. */
@SpringBootTest(properties = { "notificacoes.vigia.ligado=true", "notificacoes.vigia.intervalo=300ms",
		"notificacoes.vigia.limite=3", "notificacoes.fila.esperas=6s", "notificacoes.aviso.espera=20ms",
		"notificacoes.aviso.sorteio=0ms" })
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class VigiaTest {

	private static final Duration LIMITE = Duration.ofSeconds(30);

	@Autowired
	private MedidorRabbitClient medidorRabbitClient;

	@Autowired
	private MedidorKafkaClient medidorKafkaClient;

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private KafkaTemplate<Object, Object> kafkaTemplate;

	@Autowired
	private RabbitListenerEndpointRegistry rabbitListenerEndpointRegistry;

	@Autowired
	private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@BeforeEach
	void preparar() {
		avisadorFalso.voltarAoNormal();
	}

	@AfterEach
	void esvaziar() {
		avisadorFalso.voltarAoNormal();
		rabbitListenerEndpointRegistry.start();
		leitorPrincipal().start();
		await().atMost(LIMITE).until(() -> medidorRabbitClient.esperando() + medidorKafkaClient.esperando() == 0);
	}

	@Test
	void consumidorParadoNoRabbitAlertaEDepoisNormaliza(CapturedOutput log) {
		rabbitListenerEndpointRegistry.stop();
		publicarNoRabbit(5);

		esperarNoLog(log, "ALERTA: fila do RabbitMQ crescendo, com 5 mensagens esperando (limite 3)");
		assertThat(log).doesNotContain("ALERTA: fila do Kafka");

		rabbitListenerEndpointRegistry.start();
		esperarNoLog(log, "Fila do RabbitMQ voltou ao normal");
	}

	@Test
	void consumidorParadoNoKafkaAlertaEDepoisNormaliza(CapturedOutput log) {
		leitorPrincipal().stop();
		publicarNoKafka(5);

		esperarNoLog(log, "ALERTA: fila do Kafka crescendo, com 5 mensagens esperando (limite 3)");
		assertThat(log).doesNotContain("ALERTA: fila do RabbitMQ");

		leitorPrincipal().start();
		esperarNoLog(log, "Fila do Kafka voltou ao normal");
	}

	/**
	 * Cenário: os consumidores funcionam, mas o serviço externo caiu. A fila principal fica vazia, e tudo está nas esperas.
	 * Esperado: o alerta sai do mesmo jeito. É a queda mais provável, e a mais fácil de não ver.
	 */
	@Test
	void mensagensNasEsperasTambemContam(CapturedOutput log) {
		avisadorFalso.responder(chamada -> 504);
		publicarNoRabbit(5);
		publicarNoKafka(5);

		esperarNoLog(log, "ALERTA: fila do RabbitMQ");
		esperarNoLog(log, "ALERTA: fila do Kafka");
	}

	private void publicarNoRabbit(int quantas) {
		for (int i = 0; i < quantas; i++) {
			rabbitTemplate.send(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA,
					MessageBuilder.withBody(evento(i)).setContentType("application/json").build());
		}
	}

	private void publicarNoKafka(int quantas) {
		for (int i = 0; i < quantas; i++) { // a chave muda, para cair em partições diferentes: a medida soma todas
			kafkaTemplate.send(KafkaConfig.TOPICO, Integer.toString(i), evento(i)).join();
		}
	}

	private static byte[] evento(int transferenciaId) {
		return "{\"versao\": 1, \"eventoId\": \"%s\", \"transferenciaId\": %d, \"recebedorId\": 3, \"valor\": 30.00}"
			.formatted(UUID.randomUUID(), transferenciaId)
			.getBytes(StandardCharsets.UTF_8);
	}

	private MessageListenerContainer leitorPrincipal() {
		return kafkaListenerEndpointRegistry.getListenerContainers()
			.stream()
			.filter(leitor -> List.of(KafkaConfig.TOPICO).equals(List.of(leitor.getContainerProperties().getTopics())))
			.findFirst()
			.orElseThrow();
	}

	private static void esperarNoLog(CapturedOutput log, String texto) {
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains(texto));
	}

}
