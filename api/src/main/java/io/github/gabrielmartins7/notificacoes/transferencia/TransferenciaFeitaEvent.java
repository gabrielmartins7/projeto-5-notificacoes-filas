package io.github.gabrielmartins7.notificacoes.transferencia;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * O que a carteira conta quando uma transferência termina. Na fila, isto é um JSON:
 * <pre>
 * {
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
 * @param eventoId identifica ESTE evento. A mesma mensagem pode chegar duas vezes, e é por ele que vamos saber
 */
public record TransferenciaFeitaEvent(UUID eventoId, Long transferenciaId, Long recebedorId, BigDecimal valor,
		Instant ocorridaEm) {

	/** Um JSON válido, mas sem o essencial, também é mensagem com defeito: {@code {"oi": 1}} não pode virar aviso. */
	public TransferenciaFeitaEvent {
		Objects.requireNonNull(eventoId, "eventoId é obrigatório");
		Objects.requireNonNull(transferenciaId, "transferenciaId é obrigatório");
		Objects.requireNonNull(recebedorId, "recebedorId é obrigatório");
	}

}
