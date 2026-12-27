package io.github.gabrielmartins7.notificacoes.falha;

/** O filtro da lista. Não é uma coluna: sai de {@code reprocessada_em}, nula ou não. */
enum SituacaoEnum {

	/** Esperando alguém decidir. */
	PENDENTE,

	/** Já devolvida à fila. Se falhar de novo, aparece como OUTRA falha, pendente. */
	REPROCESSADA

}
