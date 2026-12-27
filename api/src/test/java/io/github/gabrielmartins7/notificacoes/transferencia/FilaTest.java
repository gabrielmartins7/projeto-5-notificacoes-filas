package io.github.gabrielmartins7.notificacoes.transferencia;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * O caminho da mensagem, do exchange até o listener, com um RabbitMQ de verdade.
 *
 * <p>A entrega acontece em outra thread, um pouco depois do envio. Por isso os testes usam {@code await()}: "confira
 * várias vezes, por até 15 segundos". Um {@code Thread.sleep} fixo seria lento ou falharia de vez em quando.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.concurrency=1") // um só, para a ordem ser garantida
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // deixa o teste ler o que foi escrito no log
class FilaTest {

	private static final Duration LIMITE = Duration.ofSeconds(15);

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private RabbitAdmin rabbitAdmin;

	@Autowired
	private RabbitListenerEndpointRegistry listenerRegistry; // liga e desliga os @RabbitListener

	@Autowired
	private RabbitMQContainer rabbitContainer;

	@AfterEach
	void religaOConsumidor() {
		listenerRegistry.start();
	}

	@Test
	void mensagemPublicadaChegaAoListener(CapturedOutput log) {
		publicar(FilaConfig.TRANSFERENCIA_FEITA, 101);

		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Transferência 101 recebida da fila"));
	}

	/** A 201 tem um endereço que ninguém pediu. A 202, enviada depois, prova que a 201 já teria chegado. */
	@Test
	void mensagemComOutroEnderecoNaoEntraNaFila(CapturedOutput log) {
		publicar("transferencia.recusada", 201);
		publicar(FilaConfig.TRANSFERENCIA_FEITA, 202);

		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Transferência 202 recebida da fila"));
		assertThat(log).doesNotContain("Transferência 201 recebida");
	}

	/** O motivo de existir uma fila: com o consumidor desligado e o RabbitMQ reiniciado, nada se perde. */
	@Test
	void mensagemEsperaOConsumidorVoltarMesmoComORabbitReiniciado(CapturedOutput log) throws Exception {
		listenerRegistry.stop();
		publicar(FilaConfig.TRANSFERENCIA_FEITA, 301);
		await().atMost(LIMITE).until(() -> mensagensNaFila() == 1);

		noRabbit("rabbitmqctl", "stop_app");
		noRabbit("rabbitmqctl", "start_app");
		assertThat(log).doesNotContain("Transferência 301 recebida");

		listenerRegistry.start();
		await().atMost(LIMITE.multipliedBy(2))
			.untilAsserted(() -> assertThat(log).contains("Transferência 301 recebida da fila"));
	}

	/** Pergunta ao próprio RabbitMQ. O tipo não muda depois de criada: errar aqui custaria uma migração. */
	@Test
	void filaEhDuravelEDoTipoQuorum() throws Exception {
		assertThat(noRabbit("rabbitmqctl", "-q", "list_queues", "name", "type", "durable"))
			.containsPattern(FilaConfig.FILA + "\\s+quorum\\s+true");
	}

	private void publicar(String routingKey, long transferenciaId) {
		rabbitTemplate.convertAndSend(FilaConfig.EXCHANGE, routingKey, new TransferenciaFeitaEvent(1, UUID.randomUUID(),
				transferenciaId, 3L, new BigDecimal("30.00"), Instant.parse("2026-12-26T12:00:00Z")));
	}

	private long mensagensNaFila() {
		return rabbitAdmin.getQueueInfo(FilaConfig.FILA).getMessageCount();
	}

	/** Roda um comando dentro do container, como o "docker compose exec". */
	private String noRabbit(String... comando) throws Exception {
		var resultado = rabbitContainer.execInContainer(comando);
		assertThat(resultado.getExitCode()).as(resultado.getStderr()).isZero();
		return resultado.getStdout();
	}

}
