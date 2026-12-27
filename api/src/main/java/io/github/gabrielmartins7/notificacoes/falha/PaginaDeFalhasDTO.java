package io.github.gabrielmartins7.notificacoes.falha;

import java.util.List;

/** @param proximo passe em {@code ?antesDe=} para ver as mais antigas; nulo quando não há mais */
record PaginaDeFalhasDTO(List<FalhaResumoDTO> falhas, Long proximo) {

	/** Recebe uma linha a MAIS que o tamanho pedido: se ela veio, existe outra página. O mesmo truque do extrato. */
	static PaginaDeFalhasDTO de(List<FalhaDomain> linhas, int tamanho) {
		List<FalhaResumoDTO> pagina = linhas.stream().limit(tamanho).map(FalhaResumoDTO::de).toList();
		return new PaginaDeFalhasDTO(pagina, linhas.size() > tamanho ? pagina.getLast().id() : null);
	}

}
