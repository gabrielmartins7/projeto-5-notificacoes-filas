package io.github.gabrielmartins7.notificacoes.kafka;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalso;
import io.github.gabrielmartins7.notificacoes.seguranca.CarteiraFalsa;
import io.github.gabrielmartins7.notificacoes.seguranca.CarteiraFalsaConfig;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaConfig;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** O mesmo fluxo pelo Kafka: aviso, novas tentativas, falhas, e o que só ele faz, reler. */
@SpringBootTest(properties = { "notificacoes.fila.esperas=1s", "notificacoes.aviso.espera=20ms",
		"notificacoes.aviso.sorteio=0ms" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, CarteiraFalsaConfig.class })
@ExtendWith(OutputCaptureExtension.class)
class KafkaTest {

	private static final Duration LIMITE = Duration.ofSeconds(30);

	@Autowired
	private KafkaTemplate<Object, Object> kafkaTemplate;

	@Autowired
	private ConsumerFactory<String, byte[]> consumerFactory;

	@Autowired
	private KafkaAdmin kafkaAdmin;

	@Autowired
	private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

	@Autowired
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private AvisadorFalso avisadorFalso;

	@Autowired
	private CarteiraFalsa carteiraFalsa;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private MockMvc mockMvc;

	@BeforeEach
	void preparar() {
		avisadorFalso.voltarAoNormal();
		jdbcClient.sql("DELETE FROM falha").update();
	}

	@Test
	void avisaEContinuaORastreio(CapturedOutput log) {
		String rastreioId = UUID.randomUUID().toString();
		publicar("3", json(1), rastreioId);

		esperarNoLog(log, "Aviso da transferência 1 enviado");
		assertThat(avisadorFalso.chamadas).hasValue(1);
		assertThat(log.toString().lines().filter(linha -> linha.contains("Aviso da transferência 1 enviado")))
			.singleElement()
			.asString()
			.contains(rastreioId);
	}

	/** Cenário: durante a troca de broker, o mesmo evento chega pelos dois. Esperado: um aviso só. */
	@Test
	void mesmoEventoPelosDoisBrokersAvisaUmaVez(CapturedOutput log) {
		String conteudo = json(2);
		publicar("3", conteudo, null);
		esperarNoLog(log, "Aviso da transferência 2 enviado");

		rabbitTemplate.send(FilaConfig.EXCHANGE, FilaConfig.TRANSFERENCIA_FEITA,
				MessageBuilder.withBody(conteudo.getBytes(StandardCharsets.UTF_8))
					.setContentType("application/json")
					.build());

		esperarNoLog(log, "Transferência 2 já tinha sido avisada");
		assertThat(avisadorFalso.chamadas).hasValue(1);
	}

	/**
	 * Cenário: o serviço externo falha na primeira mensagem, e há outra atrás dela na mesma partição.
	 * Esperado: a segunda não espera. A primeira tenta de novo depois, em outro tópico, e também é avisada.
	 */
	@Test
	void quemFalhaNaoSeguraAParticao(CapturedOutput log) {
		avisadorFalso.responder(chamada -> chamada <= 4 ? 504 : 204); // as 4 tentativas da primeira mensagem
		publicar("3", json(3), null);
		publicar("3", json(4), null);

		esperarNoLog(log, "Aviso da transferência 3 enviado");
		assertThat(log.toString().indexOf("Aviso da transferência 4 enviado")).isPositive()
			.isLessThan(log.toString().indexOf("Aviso da transferência 3 enviado"));
		assertThat(falhas()).isEmpty();
	}

	/** Cenário: um JSON quebrado na frente de um bom. Esperado: vai direto para a tabela, e o bom é avisado. */
	@Test
	void jsonQuebradoViraFalha(CapturedOutput log) {
		publicar("3", "isto nao e json", "rastreio-5");
		publicar("3", json(5), null);

		esperarNoLog(log, "Aviso da transferência 5 enviado");
		Map<String, Object> falha = esperarUmaFalha();
		assertThat(falha).containsEntry("rodadas", 1).containsEntry("rastreio_id", "rastreio-5");
		assertThat((String) falha.get("motivo")).contains("StreamReadException");
		assertThat((byte[]) falha.get("conteudo")).asString(StandardCharsets.UTF_8).isEqualTo("isto nao e json");
	}

	/** A história inteira: falha em todas as rodadas, vira linha na tabela, e o administrador reprocessa. */
	@Test
	void esgotadasAsEsperasDaParaReprocessar(CapturedOutput log) throws Exception {
		avisadorFalso.responder(chamada -> 504);
		publicar("3", json(6), "rastreio-6");
		Map<String, Object> falha = esperarUmaFalha();
		assertThat(falha).containsEntry("rodadas", 2).containsEntry("rastreio_id", "rastreio-6");
		assertThat((String) falha.get("motivo")).contains("504");

		avisadorFalso.voltarAoNormal();
		int status = mockMvc
			.perform(post("/falhas/" + falha.get("id") + "/reprocessar").header("Authorization",
					"Bearer " + carteiraFalsa.token("7", "ADMIN")))
			.andReturn()
			.getResponse()
			.getStatus();

		assertThat(status).isEqualTo(202);
		esperarNoLog(log, "Aviso da transferência 6 enviado");
	}

	/** Cenário: um serviço novo, com outro grupo, liga depois. Esperado: ele lê o que já tinha sido lido por nós. */
	@Test
	void outroGrupoLeOMesmoTopicoDesdeOInicio(CapturedOutput log) {
		publicar("3", json(7), null);
		esperarNoLog(log, "Aviso da transferência 7 enviado");

		List<String> lidas = new ArrayList<>();
		try (Consumer<String, byte[]> antifraude = consumerFactory.createConsumer("antifraude", "")) {
			antifraude.subscribe(List.of(KafkaConfig.TOPICO));
			await().atMost(LIMITE).until(() -> {
				antifraude.poll(Duration.ofMillis(200))
					.forEach(mensagem -> lidas.add(new String(mensagem.value(), StandardCharsets.UTF_8)));
				return lidas.stream().anyMatch(conteudo -> conteudo.contains("\"transferenciaId\": 7,"));
			});
		}
	}

	/**
	 * Cenário: alguém volta o grupo ao início e relê tudo, com uma mensagem boa e uma quebrada.
	 * Esperado: ninguém é avisado de novo, e a quebrada não cria uma segunda linha na tabela.
	 */
	@Test
	void relerNaoRepeteAvisoNemFalha(CapturedOutput log) throws Exception {
		publicar("3", json(8), null);
		publicar("3", "quebrada para reler", null);
		esperarNoLog(log, "Aviso da transferência 8 enviado");
		await().atMost(LIMITE).until(() -> quebradas() == 1);
		avisadorFalso.voltarAoNormal(); // zera a contagem

		MessageListenerContainer leitor = leitorPrincipal();
		leitor.stop();
		try {
			// Só dá para mexer na posição de um grupo sem ninguém lendo. Insiste até o Kafka perceber que ele saiu.
			await().atMost(LIMITE).ignoreExceptions().until(this::voltarAoInicio);
		}
		finally {
			leitor.start();
		}

		esperarNoLog(log, "Transferência 8 já tinha sido avisada");
		await().atMost(LIMITE).until(() -> contar(log, "Falha guardada") >= 2); // chegou de novo até a tabela
		assertThat(avisadorFalso.chamadas).hasValue(0);
		assertThat(quebradas()).isEqualTo(1);
	}

	private MessageListenerContainer leitorPrincipal() {
		return kafkaListenerEndpointRegistry.getListenerContainers()
			.stream()
			.filter(leitor -> List.of(KafkaConfig.TOPICO).equals(List.of(leitor.getContainerProperties().getTopics())))
			.findFirst()
			.orElseThrow();
	}

	private boolean voltarAoInicio() throws Exception {
		try (Admin admin = Admin.create(kafkaAdmin.getConfigurationProperties())) {
			Map<TopicPartition, OffsetAndMetadata> inicio = Stream.of(0, 1, 2)
				.collect(Collectors.toMap(particao -> new TopicPartition(KafkaConfig.TOPICO, particao),
						particao -> new OffsetAndMetadata(0)));
			admin.alterConsumerGroupOffsets(KafkaConfig.GRUPO, inicio).all().get();
			return true;
		}
	}

	private void publicar(String chave, String conteudo, String rastreioId) {
		ProducerRecord<Object, Object> mensagem = new ProducerRecord<>(KafkaConfig.TOPICO, chave,
				conteudo.getBytes(StandardCharsets.UTF_8));
		if (rastreioId != null) {
			mensagem.headers().add(KafkaConfig.RASTREIO_ID, rastreioId.getBytes(StandardCharsets.UTF_8));
		}
		kafkaTemplate.send(mensagem).join(); // só continua com a mensagem guardada
	}

	private Map<String, Object> esperarUmaFalha() {
		await().atMost(LIMITE).until(() -> falhas().size() == 1);
		return falhas().getFirst();
	}

	private List<Map<String, Object>> falhas() {
		return jdbcClient.sql("SELECT * FROM falha").query().listOfRows();
	}

	private int quebradas() {
		return jdbcClient.sql("SELECT count(*) FROM falha WHERE conteudo = 'quebrada para reler'::bytea")
			.query(Integer.class)
			.single();
	}

	private static long contar(CapturedOutput log, String texto) {
		return log.toString().lines().filter(linha -> linha.contains(texto)).count();
	}

	private static void esperarNoLog(CapturedOutput log, String texto) {
		await().atMost(LIMITE).untilAsserted(() -> assertThat(log).contains(texto));
	}

	private static String json(long transferenciaId) {
		return "{\"versao\": 1, \"eventoId\": \"%s\", \"transferenciaId\": %d, \"recebedorId\": 3, \"valor\": 30.00}"
			.formatted(UUID.randomUUID(), transferenciaId);
	}

}
