package io.github.gabrielmartins7.notificacoes.aviso;

import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/**
 * A regra "um evento, um aviso", mesmo que a mensagem chegue dez vezes. Isso se chama <b>idempotência</b>: repetir o
 * pedido não repete o efeito. É a mesma ideia da chave de idempotência da carteira, agora do lado de quem consome.
 */
@Service
public class AvisoService {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoService.class);

	/** Quantas linhas cada DELETE apaga. Um só para milhões passaria dos 5 s que damos ao banco. */
	private static final int LOTE_DA_LIMPEZA = 10_000;

	private final AvisoRepository avisoRepository;

	private final AvisoClient avisoClient;

	AvisoService(AvisoRepository avisoRepository, AvisoClient avisoClient) {
		this.avisoRepository = avisoRepository;
		this.avisoClient = avisoClient;
	}

	/**
	 * Reserva, avisa e anota que avisou.
	 *
	 * <p><b>Por que não numa transação só?</b> A chamada externa pode levar 16 segundos. A transação ficaria aberta
	 * esse tempo todo, prendendo uma conexão com o banco. São três passos curtos, e a reserva protege o intervalo.
	 *
	 * <p><b>O limite que sobra:</b>
	 * <pre>
	 * reserva → AVISA → (o serviço cai aqui) → anota
	 * </pre>
	 * Ninguém sabe que o aviso saiu, e ele sairá de novo. Anotar ANTES de avisar trocaria o defeito: a queda faria a
	 * pessoa nunca ser avisada. Entre repetir e perder, escolhemos repetir. Só daria para fechar esse intervalo se o
	 * serviço externo aceitasse o {@code eventoId} e recusasse a repetição ele mesmo. No celular há um remendo: veja a
	 * {@code tag} em {@link AvisoCelularClient}.
	 *
	 * @return {@code false} se este evento já tinha sido avisado antes
	 * @throws AvisoEmAndamentoException se outra cópia está sendo tratada agora
	 */
	public boolean avisarUmaVez(UUID eventoId, long transferenciaId, long recebedorId) {
		if (!avisoRepository.reservar(eventoId, transferenciaId)) {
			if (avisoRepository.jaEnviado(eventoId)) {
				return false;
			}
			throw new AvisoEmAndamentoException(eventoId);
		}
		try {
			avisoClient.avisar(recebedorId, transferenciaId);
		}
		catch (RuntimeException falha) {
			liberar(eventoId);
			throw falha; // quem decide o destino da mensagem é o FalhaNoAvisoHandler
		}
		avisoRepository.marcarEnviado(eventoId);
		return true;
	}

	/** Esquece os avisos antigos, um lote por vez, até não sobrar nenhum. Devolve quantos apagou. */
	public int apagarAntigos(Duration guardarPor) {
		int total = 0;
		int noLote;
		do {
			noLote = avisoRepository.apagarAntigos(guardarPor, LOTE_DA_LIMPEZA);
			total += noLote;
		}
		while (noLote == LOTE_DA_LIMPEZA);
		return total;
	}

	/** Se nem isto funcionar, não faz mal: a reserva vence sozinha. O erro que importa é o do aviso, e não este. */
	private void liberar(UUID eventoId) {
		try {
			avisoRepository.liberar(eventoId);
		}
		catch (DataAccessException semBanco) {
			LOG.warn("Não consegui soltar a reserva do evento {}. Ela vence sozinha", eventoId);
		}
	}

}
