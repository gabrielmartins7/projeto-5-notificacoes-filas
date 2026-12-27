package io.github.gabrielmartins7.notificacoes.limpeza;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** O que a limpeza apaga e, mais importante, o que ela NÃO apaga. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LimpezaTest {

	@Autowired
	private LimpezaJob limpezaJob;

	@Autowired
	private JdbcClient jdbcClient;

	@BeforeEach
	void esvaziar() {
		jdbcClient.sql("DELETE FROM aviso").update();
		jdbcClient.sql("DELETE FROM falha").update();
	}

	@Test
	void apagaSoOsAvisosComMaisDe30Dias() {
		aviso(1, "31 days", true);
		aviso(2, "31 days", false); // nunca foi avisado: a mensagem dele virou falha, ou se perdeu com o Kafka
		aviso(3, "29 days", true);
		aviso(4, "0 days", false);

		limpezaJob.apagarAntigos();

		assertThat(ids("SELECT transferencia_id FROM aviso ORDER BY 1")).containsExactly(3L, 4L);
	}

	/** Mais de um lote de 10 mil: sem o laço, sobrariam 5. */
	@Test
	void apagaTodosMesmoPassandoDeUmLote() {
		jdbcClient.sql("""
				INSERT INTO aviso SELECT gen_random_uuid(), n, now() - INTERVAL '40 days', now() - INTERVAL '40 days'
				FROM generate_series(1, 10005) n""").update();

		limpezaJob.apagarAntigos();

		assertThat(ids("SELECT transferencia_id FROM aviso")).isEmpty();
	}

	@Test
	void falhaPendenteNuncaEhApagada() {
		falha("pendente antiga", null);
		falha("reprocessada antiga", "91 days");
		falha("reprocessada recente", "89 days");

		limpezaJob.apagarAntigos();

		assertThat(jdbcClient.sql("SELECT motivo FROM falha ORDER BY 1").query(String.class).list())
			.containsExactly("pendente antiga", "reprocessada recente");
	}

	/** Cenário: alguém configura 7 dias, o mesmo do Kafka. Esperado: o serviço se recusa a ligar, e diz por quê. */
	@Test
	void memoriaMenorQueOTopicoEhRecusada() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new LimpezaProperties(Duration.ofDays(7), Duration.ofDays(90)))
			.withMessageContaining("tem que ser maior que o tempo do tópico");
	}

	private void aviso(long transferenciaId, String idade, boolean enviado) {
		jdbcClient.sql("""
				INSERT INTO aviso VALUES (:eventoId, :id, now() - :idade::interval,
				                          CASE WHEN :enviado THEN now() - :idade::interval END)""")
			.param("eventoId", UUID.randomUUID())
			.param("id", transferenciaId)
			.param("idade", idade)
			.param("enviado", enviado)
			.update();
	}

	/** Todas falharam há 200 dias. O que muda é se foram reprocessadas, e quando. */
	private void falha(String motivo, String reprocessadaHa) {
		jdbcClient.sql("""
				INSERT INTO falha (falha_id, conteudo, motivo, rodadas, falhou_em, reprocessada_em, reprocessada_por)
				VALUES (gen_random_uuid(), ''::bytea, :motivo, 1, now() - INTERVAL '200 days',
				        now() - :ha::interval, CASE WHEN :ha::text IS NULL THEN NULL ELSE 1 END)""")
			.param("motivo", motivo)
			.param("ha", reprocessadaHa, java.sql.Types.VARCHAR)
			.update();
	}

	private List<Long> ids(String sql) {
		return jdbcClient.sql(sql).query(Long.class).list();
	}

}
