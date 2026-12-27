package io.github.gabrielmartins7.notificacoes.falha;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Uma linha da tabela {@code falha}. O que é cada campo está na V2. */
record FalhaDomain(Long id, UUID falhaId, byte[] conteudo, String contentType, String messageId, String rastreioId,
		String motivo, int rodadas, OffsetDateTime falhouEm, OffsetDateTime reprocessadaEm, Long reprocessadaPor) {
}
