package io.github.gabrielmartins7.notificacoes.transferencia;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** O que a carteira manda, este serviço entende? As mensagens vão como texto, como as dela, e não como objeto Java. */
@SpringBootTest(properties = { "notificacoes.falha.ligado=false", // o teste lê a fila de erros direto
		"notificacoes.fila.esperas=1s", "notificacoes.aviso.espera=20ms",
		"notificacoes.aviso.sorteio=0ms" })
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ContratoTest {

	private static final Duration LIMITE = Duration.ofSeconds(20);

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private RabbitAdmin rabbitAdmin;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@BeforeEach
	void preparar() {
		avisadorFalso.voltarAoNormal();
		rabbitAdmin.purgeQueue(FilaConfig.ERROS);
	}

	/** O arquivo é uma cópia do exemplo oficial da carteira. Lá, outro teste garante que ela produz este formato. */
	@Test
	void leOExemploOficialDaCarteira(CapturedOutput log) throws Exception {
		publicar(new ClassPathResource("contrato/transferencia-feita-v1.json").getContentAsString(StandardCharsets.UTF_8),
				null);
		esperarNoLog(log, "Aviso da transferência 42 enviado");
	}

	/** Cenário: a carteira ganha um campo novo antes deste serviço. Esperado: ele o ignora e trabalha normalmente. */
	@Test
	void campoNovoEIgnorado(CapturedOutput log) {
		publicar(json("\"versao\": 1, \"moeda\": \"BRL\",", 2), null);
		esperarNoLog(log, "Aviso da transferência 2 enviado");
	}

	/** Cenário: mensagem gravada antes de existir a versão. Esperado: vale como 1. Assim, a ordem do deploy é livre. */
	@Test
	void semVersaoValeComoUm(CapturedOutput log) {
		publicar(json("", 3), null);
		esperarNoLog(log, "Aviso da transferência 3 enviado");
	}

	/** Cenário: versão que este serviço não conhece. Esperado: não adivinha. Vai para erros, sem avisar ninguém. */
	@Test
	void versaoDesconhecidaVaiParaErros() {
		publicar(json("\"versao\": 2,", 4), null);

		Message erro = rabbitTemplate.receive(FilaConfig.ERROS, LIMITE.toMillis());
		assertThat(erro).isNotNull();
		assertThat((String) erro.getMessageProperties().getHeader(FalhaNoAvisoHandler.MOTIVO)).contains("versão 2");
		assertThat(avisadorFalso.chamadas).hasValue(0);
	}

	/** Cenário: falha, espera e volta. Esperado: o número que veio da carteira está em todas as linhas. */
	@Test
	void oMesmoNumeroDoComecoAoFim(CapturedOutput log) {
		avisadorFalso.responder(chamada -> chamada <= 4 ? 504 : 204); // a primeira rodada inteira falha
		String rastreioId = UUID.randomUUID().toString();

		publicar(json("\"versao\": 1,", 5), rastreioId);

		esperarNoLog(log, "Aviso da transferência 5 enviado");
		assertThat(log.toString().lines().filter(linha -> linha.contains("[" + rastreioId + "]")))
			.extracting(linha -> linha.substring(linha.lastIndexOf(" : ") + 3).split("\\. Motivo")[0])
			.containsExactly("Transferência 5 recebida da fila", "Mensagem null foi para " + FilaConfig.FILA + ".espera-1s",
					"Transferência 5 recebida da fila", "Aviso da transferência 5 enviado");
	}

	/** O JSON quebrado nem chega ao listener. O número tem que aparecer mesmo assim, e não passar para a próxima. */
	@Test
	void mensagemQuebradaTambemERastreada(CapturedOutput log) {
		String rastreioId = UUID.randomUUID().toString();
		publicar("isto nao e json", rastreioId);
		Message erro = rabbitTemplate.receive(FilaConfig.ERROS, LIMITE.toMillis());
		assertThat(erro).isNotNull();
		assertThat(erro.getMessageProperties().getCorrelationId()).isEqualTo(rastreioId);

		// Uma para cada consumidor, e a do consumidor que tratou a quebrada está entre elas.
		for (int i = 0; i < 8; i++) {
			publicar(json("", 60 + i), null);
		}
		for (int i = 0; i < 8; i++) {
			esperarNoLog(log, "Aviso da transferência " + (60 + i) + " enviado");
		}
		assertThat(log.toString().lines().filter(linha -> linha.contains("[" + rastreioId + "]"))).singleElement()
			.asString().contains(".erros");
	}

	private void publicar(String conteudo, String rastreioId) {
		rabbitTemplate.send(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA,
				MessageBuilder.withBody(conteudo.getBytes(StandardCharsets.UTF_8))
					.setContentType("application/json")
					.setCorrelationId(rastreioId)
					.build());
	}

	/** O começo muda em cada teste. Exemplo: {@code json("\"versao\": 2,", 4)}. */
	private static String json(String comeco, long transferenciaId) {
		return "{%s \"eventoId\": \"%s\", \"transferenciaId\": %d, \"recebedorId\": 3, \"valor\": 30.00}"
			.formatted(comeco, UUID.randomUUID(), transferenciaId);
	}

	private static void esperarNoLog(CapturedOutput log, String texto) {
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains(texto));
	}

}
