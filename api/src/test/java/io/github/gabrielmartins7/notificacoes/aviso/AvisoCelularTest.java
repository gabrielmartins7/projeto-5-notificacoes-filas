package io.github.gabrielmartins7.notificacoes.aviso;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.google.auth.oauth2.ServiceAccountCredentials;
import com.sun.net.httpserver.HttpServer;
import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.seguranca.CarteiraFalsa;
import io.github.gabrielmartins7.notificacoes.seguranca.CarteiraFalsaConfig;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaConfig;
import io.github.gabrielmartins7.notificacoes.transferencia.TransferenciaFeitaEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Do celular registrado até o aviso no Firebase, que aqui é um servidor de mentira dentro do teste. */
@SpringBootTest(properties = { "notificacoes.aviso.canal=celular", "notificacoes.aviso.espera=20ms",
		"notificacoes.aviso.sorteio=0ms" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, CarteiraFalsaConfig.class })
class AvisoCelularTest {

	private static final String CELULAR = "cCelular-da-familia_01";

	private static final String TABLET = "dTablet-da-ana_0000001";

	private static final long ANA = 1;

	private static final long JOAO = 3;

	/** O que chegou ao Firebase: o endereço, o token e o corpo de cada pedido. */
	private record Pedido(String caminho, String autorizacao, JsonNode mensagem) {

		String fid() {
			return mensagem.get("fid").asString();
		}

	}

	private static final List<Pedido> PEDIDOS = new CopyOnWriteArrayList<>();

	/** Recebe o fid e devolve o status. */
	private static volatile Function<String, Integer> resposta;

	private static final HttpServer FIREBASE = ligarFirebase();

	/** A chave da conta de serviço, criada na hora: nenhuma de verdade passa perto do teste. */
	@TestBean
	private ServiceAccountCredentials contaDeServico;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CarteiraFalsa carteiraFalsa;

	@Autowired
	private AvisoService avisoService;

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private JdbcClient jdbcClient;

	static ServiceAccountCredentials contaDeServico() throws Exception {
		return ServiceAccountCredentials.newBuilder()
			.setClientEmail("avisos@prova.example")
			.setPrivateKey(KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate())
			.setProjectId("carteira-de-prova")
			.setTokenServerUri(URI.create(endereco() + "/token"))
			.setScopes(List.of("https://www.googleapis.com/auth/firebase.messaging"))
			.build();
	}

	@DynamicPropertySource
	static void enderecoDoFirebase(DynamicPropertyRegistry registro) {
		registro.add("notificacoes.celular.url", AvisoCelularTest::endereco);
	}

	@BeforeEach
	void preparar() {
		jdbcClient.sql("DELETE FROM aparelho").update();
		PEDIDOS.clear();
		resposta = fid -> 200;
	}

	@AfterAll
	static void desligar() {
		FIREBASE.stop(0);
	}

	/** O caminho inteiro: a Ana entra no app, a carteira publica a transferência, e o celular dela é avisado. */
	@Test
	void transferenciaViraAvisoNoCelular() throws Exception {
		assertThat(chamar(put("/aparelhos/" + CELULAR), ANA)).isEqualTo(204);

		rabbitTemplate.convertAndSend(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA,
				new TransferenciaFeitaEvent(1, UUID.randomUUID(), 42L, ANA, new BigDecimal("30.00"), Instant.now()));

		await().atMost(Duration.ofSeconds(20)).until(() -> PEDIDOS.size() == 1);
		Pedido pedido = PEDIDOS.getFirst();
		assertThat(pedido.caminho()).isEqualTo("/v1/projects/carteira-de-prova/messages:send");
		assertThat(pedido.autorizacao()).isEqualTo("Bearer token-do-google");
		assertThat(pedido.mensagem()).isEqualTo(new JsonMapper().readTree("""
				{ "fid": "%s",
				  "notification": { "title": "Carteira", "body": "Você recebeu uma transferência" },
				  "android": { "priority": "HIGH", "ttl": "86400s", "notification": { "tag": "transferencia-42" } } }"""
			.formatted(CELULAR)));
	}

	/** Duas pessoas, um celular. Esperado: só a última que entrou recebe, mesmo sem a primeira ter saído direito. */
	@Test
	void celularEhDaUltimaPessoaQueEntrou() throws Exception {
		chamar(put("/aparelhos/" + CELULAR), ANA);
		chamar(put("/aparelhos/" + CELULAR), JOAO);
		// A saída da Ana estava presa na rede e só chegou agora.
		assertThat(chamar(delete("/aparelhos/" + CELULAR), ANA)).isEqualTo(204);

		avisar(ANA);
		assertThat(PEDIDOS).as("a Ana não está mais neste celular").isEmpty();
		avisar(JOAO);
		assertThat(PEDIDOS).as("a saída atrasada dela não tirou o João").hasSize(1);

		chamar(delete("/aparelhos/" + CELULAR), JOAO);
		avisar(JOAO);
		assertThat(PEDIDOS).as("depois que ele sai, nada mais chega").hasSize(1);
	}

	@Test
	void soRegistraComLoginEComEnderecoValido() throws Exception {
		assertThat(mockMvc.perform(put("/aparelhos/" + CELULAR)).andReturn().getResponse().getStatus()).isEqualTo(401);
		assertThat(chamar(put("/aparelhos/curto"), ANA)).isEqualTo(400);
		assertThat(chamar(put("/aparelhos/" + "x".repeat(500)), ANA)).isEqualTo(400);
		assertThat(jdbcClient.sql("SELECT count(*) FROM aparelho").query(Long.class).single()).isZero();
	}

	/** O app foi desinstalado do tablet. Esperado: o celular recebe, e o tablet é esquecido. */
	@Test
	void aparelhoQueNaoExisteMaisEhEsquecido() throws Exception {
		chamar(put("/aparelhos/" + TABLET), ANA);
		chamar(put("/aparelhos/" + CELULAR), ANA);
		resposta = fid -> fid.equals(TABLET) ? 404 : 200;

		avisar(ANA);
		assertThat(PEDIDOS).extracting(Pedido::fid).containsExactlyInAnyOrder(TABLET, CELULAR);

		PEDIDOS.clear();
		avisar(ANA);
		assertThat(PEDIDOS).extracting(Pedido::fid).containsExactly(CELULAR);
	}

	/** Um recebeu e o outro falhou. Esperado: não insiste, porque repetiria o aviso em quem já recebeu. */
	@Test
	void bastaUmCelularReceber() throws Exception {
		chamar(put("/aparelhos/" + TABLET), ANA);
		chamar(put("/aparelhos/" + CELULAR), ANA);
		resposta = fid -> fid.equals(TABLET) ? 503 : 200;

		assertThat(avisar(ANA)).isTrue();
		assertThat(PEDIDOS).hasSize(2);
	}

	/** Firebase fora: 4 tentativas, e a exceção que manda a mensagem para a fila de espera. */
	@Test
	void firebaseForaInsiste() throws Exception {
		chamar(put("/aparelhos/" + CELULAR), ANA);
		resposta = fid -> 503;
		assertThatThrownBy(() -> avisar(ANA)).isNotInstanceOf(AvisoRecusadoException.class).hasMessageContaining("503");
		assertThat(PEDIDOS).hasSize(4);
	}

	/** Chave de outro projeto: repetir não conserta. Esperado: uma tentativa só, e fila de erros. */
	@Test
	void recusaNaoInsisteENaoEsqueceOCelular() throws Exception {
		chamar(put("/aparelhos/" + CELULAR), ANA);
		resposta = fid -> 403;
		assertThatThrownBy(() -> avisar(ANA)).isInstanceOf(AvisoRecusadoException.class);
		assertThat(PEDIDOS).hasSize(1);

		resposta = fid -> 200;
		assertThat(avisar(ANA)).as("o celular continua registrado").isTrue();
		assertThat(PEDIDOS).hasSize(2);
	}

	private boolean avisar(long recebedorId) {
		return avisoService.avisarUmaVez(UUID.randomUUID(), 42, recebedorId);
	}

	private int chamar(MockHttpServletRequestBuilder pedido, long usuarioId) throws Exception {
		String token = carteiraFalsa.token(String.valueOf(usuarioId), "USUARIO");
		return mockMvc.perform(pedido.header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
	}

	private static String endereco() {
		return "http://127.0.0.1:" + FIREBASE.getAddress().getPort();
	}

	private static HttpServer ligarFirebase() {
		try {
			HttpServer servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			servidor.createContext("/token", conversa -> responder(conversa, 200,
					"{ \"access_token\": \"token-do-google\", \"expires_in\": 3600, \"token_type\": \"Bearer\" }"));
			servidor.createContext("/v1/", conversa -> {
				Pedido pedido = new Pedido(conversa.getRequestURI().getPath(),
						conversa.getRequestHeaders().getFirst("Authorization"),
						new JsonMapper().readTree(conversa.getRequestBody().readAllBytes()).get("message"));
				PEDIDOS.add(pedido);
				int status = resposta.apply(pedido.fid());
				responder(conversa, status, status == 404
						? "{ \"error\": { \"code\": 404, \"details\": [{ \"errorCode\": \"UNREGISTERED\" }] } }" : "{}");
			});
			servidor.start();
			return servidor;
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void responder(com.sun.net.httpserver.HttpExchange conversa, int status, String corpo)
			throws IOException {
		try (conversa) {
			byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
			conversa.getResponseHeaders().add("Content-Type", "application/json");
			conversa.sendResponseHeaders(status, bytes.length);
			conversa.getResponseBody().write(bytes);
		}
	}

}
