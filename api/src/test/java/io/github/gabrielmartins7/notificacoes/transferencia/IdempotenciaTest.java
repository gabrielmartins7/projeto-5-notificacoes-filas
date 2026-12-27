package io.github.gabrielmartins7.notificacoes.transferencia;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.github.dockerjava.api.DockerClient;
import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Um evento, um aviso, não importa quantas vezes a mensagem chegue. */
@SpringBootTest(properties = { "notificacoes.fila.esperas=1s,1s,1s,1s,1s,1s,1s,1s,1s,1s,1s,1s,1s,1s,1s",
		"notificacoes.aviso.reserva=4s", "notificacoes.aviso.espera=20ms", "notificacoes.aviso.sorteio=0ms" })
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class IdempotenciaTest {

	private static final Duration LIMITE = Duration.ofSeconds(20);

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@Autowired
	private PostgreSQLContainer postgresContainer;

	@BeforeEach
	void preparar() {
		avisadorFalso.voltarAoNormal();
	}

	/**
	 * O critério de pronto da etapa. O aviso demora meio segundo de propósito: assim os 4 consumidores pegam cópias da
	 * mesma mensagem AO MESMO TEMPO, que é o caso difícil.
	 */
	@Test
	void mesmaMensagemDezVezesAvisaUmaVezSo(CapturedOutput log) {
		avisadorFalso.responder(chamada -> {
			dormir(500);
			return 204;
		});
		TransferenciaFeitaEvent evento = evento(UUID.randomUUID(), 1);

		for (int i = 0; i < 10; i++) {
			publicar(evento);
		}

		await().atMost(LIMITE).untilAsserted(() -> assertThat(vezes(log, "Transferência 1 já tinha sido avisada")).isEqualTo(9));
		assertThat(vezes(log, "Aviso da transferência 1 enviado")).isEqualTo(1);
		assertThat(avisadorFalso.chamadas).hasValue(1);
		assertThat(log).as("houve disputa de verdade").contains("está sendo avisado por outro consumidor");
	}

	/**
	 * Cenário: alguém reservou o evento e morreu antes de avisar. Esperado: enquanto a reserva vale, ninguém avisa;
	 * quando ela vence, outro assume. Sem o vencimento, este aviso nunca sairia.
	 */
	@Test
	void reservaDeQuemCaiuVenceEOutroAssume(CapturedOutput log) {
		UUID eventoId = UUID.randomUUID();
		jdbcClient.sql("INSERT INTO aviso VALUES (?, 2, now() + INTERVAL '3 seconds')").param(eventoId).update();

		publicar(evento(eventoId, 2));

		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("está sendo avisado por outro consumidor"));
		assertThat(avisadorFalso.chamadas).hasValue(0);
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Aviso da transferência 2 enviado"));
		assertThat(avisadorFalso.chamadas).hasValue(1);
	}

	/**
	 * Cenário: a cópia chega um dia depois do aviso, como numa releitura do tópico. A reserva venceu faz tempo.
	 * Esperado: quem impede a repetição agora é o {@code enviado_em}. Os outros testes não veem isto, porque neles a cópia
	 * chega com a reserva ainda valendo.
	 */
	@Test
	void copiaQueChegaDiasDepoisNaoAvisaDeNovo(CapturedOutput log) {
		UUID eventoId = UUID.randomUUID();
		jdbcClient.sql("INSERT INTO aviso VALUES (?, 4, now() - INTERVAL '1 day', now() - INTERVAL '1 day')")
			.param(eventoId)
			.update();

		publicar(evento(eventoId, 4));

		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Transferência 4 já tinha sido avisada"));
		assertThat(avisadorFalso.chamadas).hasValue(0);
	}

	/**
	 * Cenário: o banco trava por alguns segundos. Esperado: ninguém é avisado às cegas, a mensagem espera, e o aviso sai
	 * quando o banco volta. Avisar sem poder anotar seria voltar a repetir.
	 *
	 * <p>Repare no log: depois que o banco volta, aparece "está sendo avisado por outro consumidor", mas não há outro.
	 * O pedido de reserva já tinha chegado ao banco quando desistimos de esperar, e ele o executou ao voltar. Tempo
	 * esgotado NÃO quer dizer "não aconteceu". Quem resolve é o vencimento da reserva.
	 */
	@Test
	void bancoForaDoArFazAMensagemEsperar(CapturedOutput log) {
		DockerClient docker = postgresContainer.getDockerClient();
		docker.pauseContainerCmd(postgresContainer.getContainerId()).exec();
		try {
			publicar(evento(UUID.randomUUID(), 3));
			await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("foi para " + FilaConfig.FILA + ".espera-1s"));
			assertThat(avisadorFalso.chamadas).hasValue(0);
		}
		finally {
			docker.unpauseContainerCmd(postgresContainer.getContainerId()).exec();
		}
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Aviso da transferência 3 enviado"));
		assertThat(avisadorFalso.chamadas).hasValue(1);
	}

	private void publicar(TransferenciaFeitaEvent evento) {
		rabbitTemplate.convertAndSend(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA, evento);
	}

	private static TransferenciaFeitaEvent evento(UUID eventoId, long transferenciaId) {
		return new TransferenciaFeitaEvent(1, eventoId, transferenciaId, 3L, new BigDecimal("30.00"),
				Instant.parse("2026-12-27T12:00:00Z"));
	}

	private static int vezes(CapturedOutput log, String texto) {
		return log.toString().split(texto, -1).length - 1;
	}

	private static void dormir(long milissegundos) {
		try {
			Thread.sleep(milissegundos);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
	}

}
