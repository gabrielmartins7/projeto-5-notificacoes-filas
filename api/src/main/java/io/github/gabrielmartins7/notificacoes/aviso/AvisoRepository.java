package io.github.gabrielmartins7.notificacoes.aviso;

import java.time.Duration;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Repository;

/**
 * A tabela {@code aviso}: o que já foi avisado e o que está sendo avisado agora.
 *
 * <p><b>Por que SQL direto, e não JPA, como na carteira?</b> São quatro comandos numa tabela só, e o principal deles
 * ({@code ON CONFLICT}) o JPA não sabe escrever. O {@link JdbcClient} já vem no Spring.
 *
 * <p>As horas vêm do {@code now()} do banco: com várias cópias do serviço, todas olham o mesmo relógio.
 */
@Repository
class AvisoRepository {

	private final JdbcClient jdbcClient;

	private final AvisoProperties avisoProperties;

	AvisoRepository(JdbcClient jdbcClient, AvisoProperties avisoProperties) {
		this.jdbcClient = jdbcClient;
		this.avisoProperties = avisoProperties;
	}

	/**
	 * Tenta ficar com o evento. Devolve {@code true} para UM só, mesmo que dez peçam juntos.
	 * <pre>
	 * a linha não existe                       INSERT           true
	 * existe, sem envio, reserva vencida       DO UPDATE        true    quem reservou caiu no meio
	 * existe, sem envio, reserva valendo       WHERE recusa     false   outro está avisando agora
	 * existe, já enviado                       WHERE recusa     false
	 * </pre>
	 *
	 * <p><b>Por que não um SELECT antes e um INSERT depois?</b> É o erro das transferências simultâneas da carteira:
	 * dois consumidores fariam o SELECT juntos, os dois leriam "não existe", e os dois avisariam. Aqui, perguntar e
	 * gravar são um comando só, e o banco põe os pedidos da mesma chave em fila.
	 */
	boolean reservar(UUID eventoId, long transferenciaId) {
		return jdbcClient.sql("""
				INSERT INTO aviso (evento_id, transferencia_id, reservado_ate)
				VALUES (:eventoId, :transferenciaId, now() + :segundos * INTERVAL '1 second')
				ON CONFLICT (evento_id) DO UPDATE SET reservado_ate = EXCLUDED.reservado_ate
				WHERE aviso.enviado_em IS NULL AND aviso.reservado_ate <= now()
				""") // EXCLUDED = a linha que o INSERT tentou gravar
			.param("eventoId", eventoId)
			.param("transferenciaId", transferenciaId)
			.param("segundos", avisoProperties.reserva().toSeconds())
			.update() == 1; // quantas linhas mudaram: 1 = consegui, 0 = o WHERE recusou
	}

	boolean jaEnviado(UUID eventoId) {
		return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM aviso WHERE evento_id = :eventoId AND enviado_em IS NOT NULL)")
			.param("eventoId", eventoId)
			.query(Boolean.class)
			.single();
	}

	/**
	 * Insiste se o banco falhar. A pessoa JÁ foi avisada: desistir daqui faria o aviso sair de novo na próxima entrega.
	 */
	@Retryable(includes = DataAccessException.class, maxRetries = 3, delay = 500)
	public void marcarEnviado(UUID eventoId) {
		jdbcClient.sql("UPDATE aviso SET enviado_em = now() WHERE evento_id = :eventoId")
			.param("eventoId", eventoId)
			.update();
	}

	/** O aviso falhou: solta a reserva, para a próxima tentativa não ter que esperar ela vencer. */
	void liberar(UUID eventoId) {
		jdbcClient.sql("UPDATE aviso SET reservado_ate = now() WHERE evento_id = :eventoId AND enviado_em IS NULL")
			.param("eventoId", eventoId)
			.update();
	}

	/**
	 * Apaga até {@code quantos} avisos antigos.
	 *
	 * <p>A idade é conferida duas vezes de propósito. Entre a lista e o DELETE, a mensagem pode chegar de novo e reservar
	 * a linha: a segunda conferência vê a reserva nova e a deixa em paz.
	 */
	int apagarAntigos(Duration guardarPor, int quantos) {
		return jdbcClient.sql("""
				DELETE FROM aviso
				WHERE reservado_ate < now() - :segundos * INTERVAL '1 second'
				  AND evento_id IN (SELECT evento_id FROM aviso
				                    WHERE reservado_ate < now() - :segundos * INTERVAL '1 second' LIMIT :quantos)""")
			.param("segundos", guardarPor.toSeconds())
			.param("quantos", quantos)
			.update();
	}

}
