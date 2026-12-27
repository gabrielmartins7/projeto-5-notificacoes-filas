package io.github.gabrielmartins7.notificacoes.falha;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import com.github.dockerjava.api.DockerClient;
import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import io.github.gabrielmartins7.notificacoes.seguranca.CarteiraFalsa;
import io.github.gabrielmartins7.notificacoes.seguranca.CarteiraFalsaConfig;
import io.github.gabrielmartins7.notificacoes.transferencia.FalhaNoAvisoHandler;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Da fila de erros até o clique em "reprocessar", com token, banco e RabbitMQ de verdade. */
@SpringBootTest(properties = { "notificacoes.fila.esperas=1s", "notificacoes.fila.pausa=200ms",
		"notificacoes.fila.tempo-para-confirmar=2s", "notificacoes.aviso.espera=20ms", "notificacoes.aviso.sorteio=0ms" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, CarteiraFalsaConfig.class })
@ExtendWith(OutputCaptureExtension.class)
class FalhaApiTest {

	private static final Duration LIMITE = Duration.ofSeconds(20);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CarteiraFalsa carteiraFalsa;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private RabbitMQContainer rabbitContainer;

	@Autowired
	private PostgreSQLContainer postgresContainer;

	private String admin;

	@BeforeEach
	void preparar() {
		admin = carteiraFalsa.token("7", "ADMIN");
		avisadorFalso.voltarAoNormal();
		jdbcClient.sql("DELETE FROM falha").update();
	}

	/** Cenário: todas as formas de tentar sem poder. Esperado: 401 = não sei quem é; 403 = sei, e não pode. */
	@Test
	void soOAdministradorEntra() throws Exception {
		long id = inserir("motivo");
		for (MockHttpServletRequestBuilder pedido : List.of(get("/falhas"), get("/falhas/" + id),
				post("/falhas/" + id + "/reprocessar"))) {
			assertThat(mockMvc.perform(pedido).andReturn().getResponse().getStatus()).isEqualTo(401);
		}
		for (String token : List.of(carteiraFalsa.falsificado(), carteiraFalsa.vencido(), carteiraFalsa.deOutroEmissor())) {
			assertThat(chamar(get("/falhas"), token).getStatus()).isEqualTo(401);
		}
		for (String papel : new String[] { "USUARIO", null, "admin" }) {
			assertThat(chamar(get("/falhas"), carteiraFalsa.token("7", papel)).getStatus()).isEqualTo(403);
			assertThat(chamar(post("/falhas/" + id + "/reprocessar"), carteiraFalsa.token("7", papel)).getStatus())
				.isEqualTo(403);
		}
		assertThat(chamar(get("/falhas"), admin).getStatus()).isEqualTo(200);
		assertThat(chamar(get("/actuator/env"), admin).getStatus()).as("o que ninguém liberou").isEqualTo(403);
		assertThat(pendentes()).as("nenhuma tentativa reprocessou").hasSize(1);
	}

	/** A história inteira: o serviço externo cai, o aviso vira falha, ele volta, e o administrador manda de novo. */
	@Test
	void falhaApareceEEhReprocessada(CapturedOutput log) throws Exception {
		avisadorFalso.responder(chamada -> 504);
		String rastreioId = UUID.randomUUID().toString();
		String conteudo = json(1);
		publicar(conteudo, rastreioId);

		JsonNode falha = esperarUmaPendente();
		assertThat(falha.get("motivo").asString()).contains("504");
		assertThat(falha.get("rastreioId").asString()).isEqualTo(rastreioId);
		assertThat(falha.get("rodadas").asInt()).isEqualTo(2);
		assertThat(falha.has("conteudo")).as("a lista não mostra a mensagem").isFalse();
		long id = falha.get("id").asLong();
		assertThat(ler(chamar(get("/falhas/" + id), admin)).get("conteudo").asString()).isEqualTo(conteudo);

		avisadorFalso.voltarAoNormal();
		assertThat(reprocessar(id)).isEqualTo(202);

		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Aviso da transferência 1 enviado"));
		assertThat(log.toString().lines().filter(linha -> linha.contains("transferência 1 enviado"))).singleElement()
			.asString().as("o rastreio continua o mesmo").contains(rastreioId);
		assertThat(pendentes()).isEmpty();
		JsonNode reprocessada = lista("/falhas?situacao=REPROCESSADA").getFirst();
		assertThat(reprocessada.get("reprocessadaPor").asLong()).isEqualTo(7);
		assertThat(reprocessada.get("reprocessadaEm").asString()).isNotBlank();
		assertThat(reprocessar(id)).as("a segunda vez").isEqualTo(409);
	}

	/** Cenário: reprocessar um JSON quebrado. Esperado: ele falha de novo e aparece como outra falha, sem se perder. */
	@Test
	void oQueContinuaQuebradoVoltaComoOutraFalha() throws Exception {
		publicar("isto nao e json", null);
		long primeira = esperarUmaPendente().get("id").asLong();

		assertThat(reprocessar(primeira)).isEqualTo(202);

		await().atMost(LIMITE).until(() -> pendentes().size() == 1);
		assertThat(pendentes().getFirst().get("id").asLong()).isGreaterThan(primeira);
	}

	/** Cenário: seis cliques no mesmo instante. Esperado: um devolve à fila, e os outros cinco recebem 409. */
	@Test
	void cliquesSimultaneosReprocessamUmaVez() throws Exception {
		long id = inserir("motivo");
		Callable<Integer> clique = () -> reprocessar(id);
		List<Integer> respostas = new ArrayList<>();
		try (var executor = Executors.newFixedThreadPool(6)) {
			for (var resposta : executor.invokeAll(List.of(clique, clique, clique, clique, clique, clique))) {
				respostas.add(resposta.get());
			}
		}
		assertThat(respostas).containsExactlyInAnyOrder(202, 409, 409, 409, 409, 409);
	}

	/** Cenário: RabbitMQ fora na hora do clique. Esperado: 503, e a falha continua pendente para tentar depois. */
	@Test
	void semRabbitAFalhaContinuaPendente() throws Exception {
		long id = inserir("motivo");
		rabbitContainer.execInContainer("rabbitmqctl", "stop_app");
		try {
			assertThat(reprocessar(id)).isEqualTo(503);
			assertThat(pendentes()).hasSize(1);
		}
		finally {
			rabbitContainer.execInContainer("rabbitmqctl", "start_app");
		}
		await().atMost(LIMITE.multipliedBy(2)).until(() -> reprocessar(id) == 202);
	}

	/** Cenário: o banco trava na hora de guardar a falha. Esperado: o serviço insiste, e ela aparece uma vez só. */
	@Test
	void bancoForaNaoPerdeAFalha(CapturedOutput log) throws Exception {
		DockerClient docker = postgresContainer.getDockerClient();
		docker.pauseContainerCmd(postgresContainer.getContainerId()).exec();
		try {
			publicar("isto nao e json", null);
			await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Não consegui gravar a falha"));
		}
		finally {
			docker.unpauseContainerCmd(postgresContainer.getContainerId()).exec();
		}
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains("Falha guardada"));
		assertThat(pendentes()).hasSize(1);
	}

	/** Cenário: a fila entrega a mesma falha duas vezes, com um caractere que o banco recusa. Esperado: uma linha. */
	@Test
	void mesmaFalhaDuasVezesViraUmaLinha(CapturedOutput log) throws Exception {
		String falhaId = UUID.randomUUID().toString();
		for (int i = 0; i < 2; i++) {
			rabbitTemplate.send("", FilaConfig.ERROS, MessageBuilder.withBody(new byte[] { 0, -1, 65 })
				.setHeader(FalhaNoAvisoHandler.FALHA_ID, falhaId)
				.setHeader(FalhaNoAvisoHandler.MOTIVO, "motivo com \0 no meio")
				.build());
		}
		await().atMost(LIMITE)
			.until(() -> log.toString().lines().filter(linha -> linha.contains("Falha guardada")).count() == 2);
		assertThat(pendentes()).hasSize(1);
	}

	@Test
	void pagina() throws Exception {
		long primeira = inserir("a");
		long segunda = inserir("b");
		long terceira = inserir("c");
		JsonNode pagina = ler(chamar(get("/falhas?tamanho=2"), admin));
		assertThat(ids(pagina)).containsExactly(terceira, segunda);
		assertThat(pagina.get("proximo").asLong()).isEqualTo(segunda);
		pagina = ler(chamar(get("/falhas?tamanho=2&antesDe=" + segunda), admin));
		assertThat(ids(pagina)).containsExactly(primeira);
		assertThat(pagina.get("proximo").isNull()).isTrue();
	}

	@Test
	void pedidosErrados() throws Exception {
		assertThat(chamar(get("/falhas/999999"), admin).getStatus()).isEqualTo(404);
		assertThat(reprocessar(999999)).isEqualTo(404);
		for (String url : List.of("/falhas?tamanho=0", "/falhas?tamanho=101", "/falhas?situacao=XYZ", "/falhas/abc")) {
			assertThat(chamar(get(url), admin).getStatus()).as(url).isEqualTo(400);
		}
	}

	private JsonNode esperarUmaPendente() throws Exception {
		await().atMost(LIMITE).until(() -> pendentes().size() == 1);
		return pendentes().getFirst();
	}

	private List<JsonNode> pendentes() throws Exception {
		return lista("/falhas");
	}

	private List<JsonNode> lista(String url) throws Exception {
		return ler(chamar(get(url), admin)).get("falhas").valueStream().toList();
	}

	private static List<Long> ids(JsonNode pagina) {
		return pagina.get("falhas").valueStream().map(falha -> falha.get("id").asLong()).toList();
	}

	private int reprocessar(long id) throws Exception {
		return chamar(post("/falhas/" + id + "/reprocessar"), admin).getStatus();
	}

	private MockHttpServletResponse chamar(MockHttpServletRequestBuilder pedido, String token) throws Exception {
		return mockMvc.perform(pedido.header("Authorization", "Bearer " + token)).andReturn().getResponse();
	}

	private JsonNode ler(MockHttpServletResponse resposta) throws Exception {
		return jsonMapper.readTree(resposta.getContentAsString(StandardCharsets.UTF_8));
	}

	private long inserir(String motivo) {
		return jdbcClient.sql("""
				INSERT INTO falha (falha_id, conteudo, content_type, motivo, rodadas, falhou_em)
				VALUES (gen_random_uuid(), ?, 'application/json', ?, 1, now()) RETURNING id""")
			.param(json(9).getBytes(StandardCharsets.UTF_8))
			.param(motivo)
			.query(Long.class)
			.single();
	}

	private void publicar(String conteudo, String rastreioId) {
		rabbitTemplate.send(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA,
				MessageBuilder.withBody(conteudo.getBytes(StandardCharsets.UTF_8))
					.setContentType("application/json")
					.setCorrelationId(rastreioId)
					.build());
	}

	private static String json(long transferenciaId) {
		return "{\"versao\": 1, \"eventoId\": \"%s\", \"transferenciaId\": %d, \"recebedorId\": 3, \"valor\": 30.00}"
			.formatted(UUID.randomUUID(), transferenciaId);
	}

}
