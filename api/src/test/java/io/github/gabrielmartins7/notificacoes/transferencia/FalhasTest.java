package io.github.gabrielmartins7.notificacoes.transferencia;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** O que acontece com o aviso que falha. As esperas são de 1 e 2 segundos, em vez de minutos. */
@SpringBootTest(properties = { "notificacoes.falha.ligado=false", // o teste lê a fila de erros direto
		"notificacoes.fila.esperas=1s,2s", "notificacoes.fila.pausa=200ms",
		"notificacoes.aviso.espera=20ms", "notificacoes.aviso.sorteio=0ms" })
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class FalhasTest {

	private static final Duration LIMITE = Duration.ofSeconds(20);

	/** Cada rodada faz 4 tentativas rápidas. */
	private static final int POR_RODADA = 4;

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private RabbitAdmin rabbitAdmin;

	@Autowired
	private Queue errosFila;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@BeforeEach
	void preparar() {
		avisadorFalso.voltarAoNormal();
		rabbitAdmin.purgeQueue(FilaConfig.ERROS);
	}

	/** Cenário: o serviço fica fora por uma rodada inteira. Esperado: o aviso espera, volta e é enviado. */
	@Test
	void falhaQueDuraMaisEsperaEVolta(CapturedOutput log) {
		avisadorFalso.responder(chamada -> chamada <= POR_RODADA ? 504 : 204);

		publicar(json(1));

		esperarNoLog(log, "espera-1s");
		assertThat(log).doesNotContain("Aviso da transferência 1 enviado");
		esperarNoLog(log, "Aviso da transferência 1 enviado");
		assertThat(avisadorFalso.chamadas).hasValue(POR_RODADA + 1);
		assertThat(rabbitTemplate.receive(FilaConfig.ERROS)).isNull();
	}

	/** Cenário: nunca funciona. Esperado: passa pelas duas esperas, na ordem, e termina na fila de erros, inteiro. */
	@Test
	void falhaQueNaoPassaTerminaNaFilaDeErros(CapturedOutput log) {
		avisadorFalso.responder(chamada -> 504);
		String conteudo = json(2);

		publicar(conteudo);

		Message erro = rabbitTemplate.receive(FilaConfig.ERROS, LIMITE.toMillis());
		assertThat(erro).isNotNull();
		assertThat(new String(erro.getBody(), StandardCharsets.UTF_8)).isEqualTo(conteudo);
		assertThat(erro.getMessageProperties().getMessageId()).isEqualTo("mensagem-de-teste");
		assertThat((String) erro.getMessageProperties().getHeader(FalhaNoAvisoHandler.MOTIVO)).contains("504");
		assertThat((String) erro.getMessageProperties().getHeader(FalhaNoAvisoHandler.FALHOU_EM)).isNotBlank();
		assertThat(avisadorFalso.chamadas).hasValue(3 * POR_RODADA); // a primeira vez e as duas voltas
		assertThat(log.toString()).containsSubsequence("espera-1s", "espera-2s", ".erros");
	}

	/** Cenário: mensagem com defeito. Esperado: erros na hora, sem incomodar o serviço externo, e a próxima passa. */
	@ParameterizedTest
	@ValueSource(strings = { "isto nao e json", "{}", "{\"eventoId\": \"nao-e-uuid\"}" })
	void mensagemComDefeitoVaiDiretoParaErros(String defeituosa, CapturedOutput log) {
		publicar(defeituosa);
		publicar(json(3));

		Message erro = rabbitTemplate.receive(FilaConfig.ERROS, LIMITE.toMillis());
		assertThat(erro).isNotNull();
		assertThat(new String(erro.getBody(), StandardCharsets.UTF_8)).isEqualTo(defeituosa);
		esperarNoLog(log, "Aviso da transferência 3 enviado");
		assertThat(avisadorFalso.chamadas).as("só a mensagem boa").hasValue(1);
		assertThat(log).doesNotContain(".espera-");
	}

	/** Cenário: o serviço externo diz que o pedido está errado (400). Esperado: uma chamada só, e erros. */
	@Test
	void recusaNaoETentadaDeNovo() {
		avisadorFalso.responder(chamada -> 400);
		publicar(json(4));
		assertThat(rabbitTemplate.receive(FilaConfig.ERROS, LIMITE.toMillis())).isNotNull();
		assertThat(avisadorFalso.chamadas).hasValue(1);
	}

	/** Cenário: 429, "pedidos demais". É 4xx, mas passa sozinho. Esperado: tenta de novo. */
	@Test
	void pedidosDemaisETentadoDeNovo(CapturedOutput log) {
		avisadorFalso.responder(chamada -> chamada == 1 ? 429 : 204);
		publicar(json(5));
		esperarNoLog(log, "Aviso da transferência 5 enviado");
		assertThat(avisadorFalso.chamadas).hasValue(2);
	}

	/**
	 * Cenário: alguém apagou a fila de erros. Esperado: a mensagem não é dada como resolvida; quando a fila volta, ela
	 * aparece lá. Sem conferir a devolução, o RabbitMQ a jogaria fora em silêncio.
	 */
	@Test
	void semFilaDeErrosAMensagemNaoSePerde(CapturedOutput log) {
		rabbitAdmin.deleteQueue(FilaConfig.ERROS);
		try {
			publicar("defeituosa");
			esperarNoLog(log, "Não consegui guardar a mensagem");
			// Mais de 20 tentativas: o limite de devoluções em que o RabbitMQ apagaria a mensagem.
			await().pollDelay(Duration.ofSeconds(5)).until(() -> true);
		}
		finally {
			rabbitAdmin.declareQueue(errosFila);
		}
		assertThat(rabbitTemplate.receive(FilaConfig.ERROS, LIMITE.toMillis())).isNotNull();
	}

	private void publicar(String conteudo) {
		rabbitTemplate.send(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA,
				MessageBuilder.withBody(conteudo.getBytes(StandardCharsets.UTF_8))
					.setContentType("application/json")
					.setMessageId("mensagem-de-teste")
					.build());
	}

	private static String json(long transferenciaId) {
		return "{\"eventoId\":\"%s\",\"transferenciaId\":%d,\"recebedorId\":3,\"valor\":30.00}"
			.formatted(UUID.randomUUID(), transferenciaId);
	}

	private static void esperarNoLog(CapturedOutput log, String texto) {
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains(texto));
	}

}
