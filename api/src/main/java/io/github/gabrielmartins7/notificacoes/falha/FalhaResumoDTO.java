package io.github.gabrielmartins7.notificacoes.falha;

import java.time.OffsetDateTime;

/**
 * Uma linha da lista. Sem o conteúdo da mensagem, que só aparece ao abrir uma falha: numa lista de cem, ninguém precisa
 * ver cem valores de transferência.
 *
 * @param rastreioId procure por ele nos logs dos dois serviços para ver a história inteira
 */
record FalhaResumoDTO(Long id, String motivo, int rodadas, OffsetDateTime falhouEm, String rastreioId,
		OffsetDateTime reprocessadaEm, Long reprocessadaPor) {

	static FalhaResumoDTO de(FalhaDomain falha) {
		return new FalhaResumoDTO(falha.id(), falha.motivo(), falha.rodadas(), falha.falhouEm(), falha.rastreioId(),
				falha.reprocessadaEm(), falha.reprocessadaPor());
	}

}
