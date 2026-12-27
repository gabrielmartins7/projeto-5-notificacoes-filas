package io.github.gabrielmartins7.notificacoes.transferencia;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * O que a carteira conta quando uma transferência termina. Na fila, isto é um JSON:
 * <pre>
 * {
 *   "versao": 1,
 *   "eventoId": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
 *   "transferenciaId": 42,
 *   "recebedorId": 3,
 *   "valor": 30.00,
 *   "ocorridaEm": "2026-12-26T22:02:35Z"
 * }
 * </pre>
 *
 * <p><b>É um evento, e não uma ordem.</b> O nome está no passado: "transferência feita", e não "envie um aviso".
 * A carteira só conta o que aconteceu, sem saber quem escuta. Amanhã um antifraude pode ouvir o mesmo evento, sem
 * mudar uma linha dela.
 *
 * <p><b>Sem nome, CPF nem e-mail:</b> a mensagem fica guardada na fila, aparece no painel e pode ir para o log.
 *
 * <p><b>O contrato é da carteira</b>, que tem o exemplo oficial. Uma cópia está nos testes, em
 * {@code contrato/transferencia-feita-v1.json}. O que fazer com cada diferença:
 * <pre>
 * campo que não conheço        ignoro: ela pode acrescentar campos sem me avisar
 * sem versão                   vale como 1: são as mensagens de antes de a versão existir
 * versão que não conheço       fila de erros: adivinhar o significado seria pior do que não avisar
 * </pre>
 * A última não se perde. Depois de atualizar este serviço para entender a versão nova, basta reprocessar.
 *
 * @param versao a versão do FORMATO da mensagem, e não a do programa
 * @param eventoId identifica ESTE evento. A mesma mensagem pode chegar duas vezes, e é por ele que vamos saber
 */
public record TransferenciaFeitaEvent(Integer versao, UUID eventoId, Long transferenciaId, Long recebedorId,
		BigDecimal valor, Instant ocorridaEm) {

	static final int VERSAO = 1;

	/** Um JSON válido, mas sem o essencial, também é mensagem com defeito: {@code {"oi": 1}} não pode virar aviso. */
	public TransferenciaFeitaEvent {
		versao = versao == null ? VERSAO : versao;
		if (versao != VERSAO) {
			throw new IllegalArgumentException("versão " + versao + " do evento não é conhecida por este serviço");
		}
		Objects.requireNonNull(eventoId, "eventoId é obrigatório");
		Objects.requireNonNull(transferenciaId, "transferenciaId é obrigatório");
		Objects.requireNonNull(recebedorId, "recebedorId é obrigatório");
	}

}
