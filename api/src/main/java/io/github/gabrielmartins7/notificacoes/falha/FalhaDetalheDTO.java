package io.github.gabrielmartins7.notificacoes.falha;

import java.nio.charset.StandardCharsets;

/** @param conteudo a mensagem como chegou. É texto, e não um objeto JSON, porque pode estar quebrada */
record FalhaDetalheDTO(FalhaResumoDTO falha, String conteudo) {

	static FalhaDetalheDTO de(FalhaDomain falha) {
		return new FalhaDetalheDTO(FalhaResumoDTO.de(falha), new String(falha.conteudo(), StandardCharsets.UTF_8));
	}

}
