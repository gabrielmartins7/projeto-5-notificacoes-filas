package io.github.gabrielmartins7.notificacoes.falha;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A tabela {@code falha}. */
@Repository
class FalhaRepository {

	private final JdbcClient jdbcClient;

	FalhaRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/** Guardar duas vezes a mesma falha dá no mesmo: a segunda não faz nada. */
	void guardar(FalhaDomain falha) {
		jdbcClient.sql("""
				INSERT INTO falha (falha_id, conteudo, content_type, message_id, rastreio_id, motivo, rodadas, falhou_em)
				VALUES (:falhaId, :conteudo, :contentType, :messageId, :rastreioId, :motivo, :rodadas, :falhouEm)
				ON CONFLICT (falha_id) DO NOTHING""")
			.paramSource(falha)
			.update();
	}

	/** Da mais nova para a mais velha. {@code antesDe} continua de onde a página anterior parou, como no extrato. */
	List<FalhaDomain> listar(SituacaoEnum situacao, long antesDe, int quantas) {
		// Texto fixo escolhido por nós. Nunca junte ao SQL algo que veio do usuário: seria a porta da injeção de SQL.
		String filtro = situacao == SituacaoEnum.PENDENTE ? "reprocessada_em IS NULL" : "reprocessada_em IS NOT NULL";
		return jdbcClient.sql("SELECT * FROM falha WHERE id < :antesDe AND " + filtro + " ORDER BY id DESC LIMIT :quantas")
			.param("antesDe", antesDe)
			.param("quantas", quantas)
			.query(FalhaDomain.class)
			.list();
	}

	Optional<FalhaDomain> buscar(long id) {
		return jdbcClient.sql("SELECT * FROM falha WHERE id = :id").param("id", id).query(FalhaDomain.class).optional();
	}

	/** Tranca a linha até o fim da transação: um segundo clique espera aqui, e só depois lê. */
	Optional<FalhaDomain> trancar(long id) {
		return jdbcClient.sql("SELECT * FROM falha WHERE id = :id FOR UPDATE")
			.param("id", id)
			.query(FalhaDomain.class)
			.optional();
	}

	void marcarReprocessada(long id, long usuarioId) {
		jdbcClient.sql("UPDATE falha SET reprocessada_em = now(), reprocessada_por = :usuarioId WHERE id = :id")
			.param("id", id)
			.param("usuarioId", usuarioId)
			.update();
	}

	/** Com {@code reprocessada_em} nula, a comparação dá nulo, e a linha fica: a pendente nunca é apagada. */
	int apagarReprocessadas(Duration guardarPor) {
		return jdbcClient.sql("DELETE FROM falha WHERE reprocessada_em < now() - :segundos * INTERVAL '1 second'")
			.param("segundos", guardarPor.toSeconds())
			.update();
	}

}
