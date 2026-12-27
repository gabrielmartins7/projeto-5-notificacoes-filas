package io.github.gabrielmartins7.notificacoes.transferencia;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.is;

/** Da fila até o serviço externo, que falha, demora e volta. As esperas são encurtadas aqui. */
@SpringBootTest(properties = { "notificacoes.aviso.espera=20ms", "notificacoes.aviso.sorteio=0ms",
		"notificacoes.aviso.tempo-para-responder=60s" }) // para o aviso "preso" não virar tempo esgotado
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class AvisoDeRecebimentoTest {

	private static final Duration LIMITE = Duration.ofSeconds(20);

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private RabbitAdmin rabbitAdmin;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@Autowired
	private RabbitMQContainer rabbitContainer;

	@BeforeEach
	void preparar() {
		// Um dos testes derruba as conexões. Só começa com os 4 consumidores de volta.
		await().atMost(LIMITE).ignoreExceptions()
			.until(() -> rabbitAdmin.getQueueInfo(FilaConfig.FILA).getConsumerCount() == 4);
		rabbitAdmin.purgeQueue(FilaConfig.FILA); // sobra de um teste que falhou contaria como tentativa neste
		avisadorFalso.voltarAoNormal();
	}

	@Test
	void avisaUmaVezPorMensagem(CapturedOutput log) {
		publicar(1);
		esperarNoLog(log, "Aviso da transferência 1 enviado");
		assertThat(avisadorFalso.chamadas).hasValue(1);
	}

	/** Cenário: falha nas duas primeiras e funciona na terceira. Esperado: insiste até conseguir, e para. */
	@Test
	void falhaPassageiraTentaDeNovo(CapturedOutput log) {
		avisadorFalso.responder(chamada -> chamada < 3 ? 504 : 204);
		publicar(2);
		esperarNoLog(log, "Aviso da transferência 2 enviado");
		assertThat(avisadorFalso.chamadas).hasValue(3);
	}

	/** Cenário: nunca funciona. Esperado: desiste na quarta, sem repetir para sempre, e a próxima passa. */
	@Test
	void falhaDefinitivaNaoTravaAFila(CapturedOutput log) {
		avisadorFalso.responder(chamada -> 504);
		publicar(3);
		esperarNoLog(log, "Aviso da transferência 3 descartado");
		assertThat(avisadorFalso.chamadas).hasValue(4);

		avisadorFalso.voltarAoNormal();
		publicar(4);
		esperarNoLog(log, "Aviso da transferência 4 enviado");
		assertThat(avisadorFalso.chamadas).as("a 3 não voltou para a fila").hasValue(1);
	}

	/** Cenário: o serviço externo está lento, e há 8 mensagens. Esperado: 4 tratadas ao mesmo tempo, nunca mais. */
	@Test
	void trataQuatroAoMesmoTempo() throws Exception {
		AtomicInteger agora = new AtomicInteger();
		AtomicInteger maximo = new AtomicInteger();
		CountDownLatch quatroJuntas = new CountDownLatch(4);
		avisadorFalso.responder(chamada -> {
			maximo.accumulateAndGet(agora.incrementAndGet(), Math::max);
			quatroJuntas.countDown();
			esperar(quatroJuntas); // ninguém sai antes de as quatro chegarem
			agora.decrementAndGet();
			return 204;
		});
		for (int i = 0; i < 8; i++) {
			publicar(100 + i);
		}
		assertThat(quatroJuntas.await(20, TimeUnit.SECONDS)).isTrue();
		await().atMost(LIMITE).untilAtomic(avisadorFalso.chamadas, is(8));
		assertThat(maximo).hasValue(4);
	}

	/** Cenário: um aviso preso e outros 11 na fila. Esperado: os 11 saem pelos consumidores livres (prefetch=1). */
	@Test
	void avisoPresoNaoSeguraOsOutros() {
		CountDownLatch soltar = new CountDownLatch(1);
		avisadorFalso.responder(chamada -> {
			if (chamada == 1) {
				esperar(soltar);
			}
			return 204;
		});
		for (int i = 0; i < 12; i++) {
			publicar(200 + i);
		}
		try {
			await().atMost(LIMITE).untilAtomic(avisadorFalso.chamadas, is(12)); // com o primeiro ainda preso
		}
		finally {
			soltar.countDown();
		}
	}

	/**
	 * Cenário: a conexão com o RabbitMQ cai DEPOIS de avisar e ANTES do ack. É o que acontece se o serviço morrer.
	 * Esperado: a mensagem não se perde, e volta. O preço aparece aqui: a pessoa é avisada duas vezes.
	 */
	@Test
	void quedaAntesDoAckEntregaDeNovo() throws Exception {
		CountDownLatch chegou = new CountDownLatch(1);
		CountDownLatch liberar = new CountDownLatch(1);
		avisadorFalso.responder(chamada -> {
			if (chamada == 1) {
				chegou.countDown();
				esperar(liberar);
			}
			return 204;
		});
		publicar(5);
		assertThat(chegou.await(20, TimeUnit.SECONDS)).isTrue();

		assertThat(rabbitContainer.execInContainer("rabbitmqctl", "close_all_connections", "teste").getExitCode())
			.isZero();

		// O primeiro só é solto DEPOIS da segunda entrega. Se soltasse antes, ele poderia dar o ack antes da queda.
		await().atMost(Duration.ofSeconds(25)).untilAtomic(avisadorFalso.chamadas, is(2));
		liberar.countDown();
	}

	private void publicar(long transferenciaId) {
		rabbitTemplate.convertAndSend(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA, new TransferenciaFeitaEvent(
				UUID.randomUUID(), transferenciaId, 3L, new BigDecimal("30.00"), Instant.parse("2026-12-26T12:00:00Z")));
	}

	private static void esperarNoLog(CapturedOutput log, String texto) {
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains(texto));
	}

	/** Com limite: um teste quebrado falha, em vez de ficar parado para sempre. */
	private static void esperar(CountDownLatch sinal) {
		try {
			sinal.await(30, TimeUnit.SECONDS);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
	}

}
