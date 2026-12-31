package io.github.gabrielmartins7.notificacoes.aparelho;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A tabela {@code aparelho}. */
@Repository
class AparelhoRepository {

	private final JdbcClient jdbcClient;

	AparelhoRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/** Celular novo: cria. Já conhecido: troca o dono. Um comando só, para dois pedidos juntos não darem erro. */
	void salvar(String fid, long usuarioId) {
		jdbcClient.sql("""
				INSERT INTO aparelho (fid, usuario_id) VALUES (:fid, :usuarioId)
				ON CONFLICT (fid) DO UPDATE SET usuario_id = EXCLUDED.usuario_id, visto_em = now()
				""")
			.param("fid", fid)
			.param("usuarioId", usuarioId)
			.update();
	}

	List<String> buscarFids(long usuarioId, int noMaximo) {
		return jdbcClient
			.sql("SELECT fid FROM aparelho WHERE usuario_id = :usuarioId ORDER BY visto_em DESC LIMIT :noMaximo")
			.param("usuarioId", usuarioId)
			.param("noMaximo", noMaximo)
			.query(String.class)
			.list();
	}

	void apagar(String fid, long usuarioId) {
		jdbcClient.sql("DELETE FROM aparelho WHERE fid = :fid AND usuario_id = :usuarioId")
			.param("fid", fid)
			.param("usuarioId", usuarioId)
			.update();
	}

	void apagar(String fid) {
		jdbcClient.sql("DELETE FROM aparelho WHERE fid = :fid").param("fid", fid).update();
	}

}
