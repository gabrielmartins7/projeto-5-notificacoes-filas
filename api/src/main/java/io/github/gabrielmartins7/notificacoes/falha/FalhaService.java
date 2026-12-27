package io.github.gabrielmartins7.notificacoes.falha;

import java.time.Duration;

import io.github.gabrielmartins7.notificacoes.transferencia.FilaClient;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consultar as falhas e devolvê-las à fila. */
@Service
public class FalhaService {

	private static final Logger LOG = LoggerFactory.getLogger(FalhaService.class);

	private final FalhaRepository falhaRepository;

	private final FilaClient filaClient;

	FalhaService(FalhaRepository falhaRepository, FilaClient filaClient) {
		this.falhaRepository = falhaRepository;
		this.filaClient = filaClient;
	}

	PaginaDeFalhasDTO listar(SituacaoEnum situacao, long antesDe, int tamanho) {
		return PaginaDeFalhasDTO.de(falhaRepository.listar(situacao, antesDe, tamanho + 1), tamanho);
	}

	FalhaDetalheDTO buscar(long id) {
		return FalhaDetalheDTO.de(falhaRepository.buscar(id).orElseThrow(() -> new FalhaNaoEncontradaException(id)));
	}

	/**
	 * Devolve a mensagem à fila principal, como se tivesse acabado de chegar: com as três esperas pela frente.
	 *
	 * <p>São dois sistemas, a fila e o banco, e a queda no meio é a mesma do outbox. Por isso a ordem:
	 * <pre>
	 * 1. tranca a linha            dois administradores clicando juntos: o segundo espera e recebe "já reprocessada"
	 * 2. envia e espera o "guardei"
	 * 3. marca e COMMIT            se cair antes daqui, continua pendente, e alguém reprocessa de novo
	 * </pre>
	 * Reprocessar duas vezes não avisa duas vezes: o {@code AvisoService} reconhece o eventoId.
	 *
	 * @param usuarioId quem pediu, para o histórico
	 */
	@Transactional
	public void reprocessar(long id, long usuarioId) {
		FalhaDomain falha = falhaRepository.trancar(id).orElseThrow(() -> new FalhaNaoEncontradaException(id));
		if (falha.reprocessadaEm() != null) {
			throw new FalhaJaReprocessadaException(id);
		}
		if (!filaClient.enviar(mensagem(falha), FilaConfig.FILA)) {
			throw new FilaForaException(); // a exceção desfaz a transação, e a falha continua pendente
		}
		falhaRepository.marcarReprocessada(id, usuarioId);
		LOG.info("Falha {} devolvida à fila", id);
	}

	/** Apaga o histórico antigo. A falha pendente fica: ela ainda é um aviso que alguém não recebeu. */
	public int apagarReprocessadas(Duration guardarPor) {
		return falhaRepository.apagarReprocessadas(guardarPor);
	}

	/** O mesmo conteúdo e o mesmo rastreio. Os carimbos de rodada e motivo ficam de fora: é um recomeço. */
	private static Message mensagem(FalhaDomain falha) {
		return MessageBuilder.withBody(falha.conteudo())
			.setContentType(falha.contentType())
			.setMessageId(falha.messageId())
			.setCorrelationId(falha.rastreioId())
			.build();
	}

}
