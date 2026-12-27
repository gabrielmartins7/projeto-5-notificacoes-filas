package io.github.gabrielmartins7.notificacoes.falha;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.transferencia.FalhaNoAvisoHandler;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaConfig;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Leva cada mensagem da fila de erros para a tabela {@code falha}, onde dá para consultar. */
@Component
class FalhaListener {

	private final GuardarFalhaService guardarFalhaService;

	private final Clock clock;

	FalhaListener(GuardarFalhaService guardarFalhaService, Clock clock) {
		this.guardarFalhaService = guardarFalhaService;
		this.clock = clock;
	}

	/**
	 * Recebe a {@link Message} inteira, e não um objeto: o conteúdo pode estar quebrado, e nem
	 * tentamos lê-lo. Veja o {@code semConversao}, na FalhaConfig.
	 */
	@RabbitListener(queues = FilaConfig.ERROS, concurrency = "1", messageConverter = "semConversao",
			autoStartup = "${notificacoes.falha.ligado}")
	void aoReceber(Message mensagem) throws InterruptedException {
		guardarFalhaService.guardar(ler(mensagem)); // desligando, isto lança, e a mensagem volta para a fila
	}

	private FalhaDomain ler(Message mensagem) {
		MessageProperties envelope = mensagem.getMessageProperties();
		// Os textos vêm de fora, e o PostgreSQL recusa o caractere zero. Sem trocá-lo, insistiríamos para sempre.
		return new FalhaDomain(null, falhaId(envelope), mensagem.getBody(), limpo(envelope.getContentType()),
				limpo(envelope.getMessageId()), limpo(envelope.getCorrelationId()),
				limpo(texto(envelope, FalhaNoAvisoHandler.MOTIVO, "motivo desconhecido")),
				envelope.getHeader(FalhaNoAvisoHandler.RODADA) instanceof Number rodada ? rodada.intValue() : 0,
				falhouEm(envelope), null, null);
	}

	/** As mensagens de antes desta versão, ou postas à mão no painel, não têm número: ganham um agora. */
	private static UUID falhaId(MessageProperties envelope) {
		try {
			return UUID.fromString(texto(envelope, FalhaNoAvisoHandler.FALHA_ID, ""));
		}
		catch (IllegalArgumentException semNumero) {
			return UUID.randomUUID();
		}
	}

	private OffsetDateTime falhouEm(MessageProperties envelope) {
		try {
			return OffsetDateTime.parse(texto(envelope, FalhaNoAvisoHandler.FALHOU_EM, ""));
		}
		catch (DateTimeParseException semHorario) {
			return clock.instant().atOffset(ZoneOffset.UTC);
		}
	}

	private static String texto(MessageProperties envelope, String header, String padrao) {
		Object valor = envelope.getHeader(header);
		return valor == null ? padrao : valor.toString();
	}

	private static String limpo(String texto) {
		return texto == null ? null : texto.replace('\0', '?');
	}

}
