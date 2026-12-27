package io.github.gabrielmartins7.notificacoes.transferencia;

import java.time.Clock;
import java.util.UUID;

import io.github.gabrielmartins7.notificacoes.aviso.AvisoEmAndamentoException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Decide o destino da mensagem que falhou. O Spring chama {@link #recover} quando o listener lança uma exceção, ou
 * quando nem consegue ler o JSON.
 * <pre>
 * falhou por quê?
 *   PASSAGEIRO  serviço ou banco fora, 504   espera 30 s, depois 5 min, depois 30 min; se ainda falhar, fila de erros
 *   DEFINITIVO  JSON quebrado, pedido recusado   fila de erros na hora: tentar de novo daria o mesmo resultado
 * </pre>
 *
 * <p>Nos dois casos a mensagem ORIGINAL sai da fila principal, e as outras continuam andando.
 */
@Component
public class FalhaNoAvisoHandler implements MessageRecoverer {

	private static final Logger LOG = LoggerFactory.getLogger(FalhaNoAvisoHandler.class);

	/** Em qual espera a mensagem já esteve: 1, 2, 3. Vai num header, como um carimbo no envelope. */
	public static final String RODADA = "notificacoes-rodada";

	public static final String MOTIVO = "notificacoes-motivo";

	public static final String FALHOU_EM = "notificacoes-falhou-em";

	/** O número da falha, só no que vai para a fila de erros. Se a cópia for repetida, o banco percebe por ele. */
	public static final String FALHA_ID = "notificacoes-falha-id";

	private final FilaClient filaClient;

	private final FilaProperties filaProperties;

	private final Clock clock;

	FalhaNoAvisoHandler(FilaClient filaClient, FilaProperties filaProperties, Clock clock) {
		this.filaClient = filaClient;
		this.filaProperties = filaProperties;
		this.clock = clock;
	}

	/** Se este método termina sem erro, o Spring dá o ack na original. Por isso a cópia tem que estar guardada antes. */
	@Override
	public void recover(Message original, Throwable erro) {
		if (FilaConfig.ERROS.equals(original.getMessageProperties().getConsumerQueue())) {
			// O FalhaListener foi interrompido, porque o serviço está desligando. Ela já está no lugar certo: só devolver.
			throw new ImmediateRequeueAmqpException("a falha ainda não foi gravada no banco", erro);
		}
		Throwable falhaPassageira = falhaPassageira(erro);
		boolean passageira = falhaPassageira != null;
		Throwable causa = passageira ? falhaPassageira : causaRaiz(erro);
		int rodada = rodada(original);
		boolean esperar = passageira && rodada < filaProperties.esperas().size();
		String destino = esperar ? FilaConfig.filaDeEspera(filaProperties.esperas().get(rodada)) : FilaConfig.ERROS;

		Message copia = MessageBuilder.fromClonedMessage(original)
			.setDeliveryMode(MessageDeliveryMode.PERSISTENT)
			.setHeader(RODADA, rodada + 1)
			.setHeader(MOTIVO, resumo(causa))
			.setHeader(FALHOU_EM, clock.instant().toString())
			.build();
		if (!esperar) {
			copia.getMessageProperties().setHeader(FALHA_ID, UUID.randomUUID().toString());
		}
		guardar(copia, destino);
		LOG.warn("Mensagem {} foi para {}. Motivo: {}", original.getMessageProperties().getMessageId(), destino,
				resumo(causa));
	}

	/**
	 * Procura, dentro do erro, uma falha que o tempo cura. Devolve {@code null} se não achar: um defeito nosso (um
	 * NullPointerException) não se cura esperando.
	 * <pre>
	 * RestClientException                  o serviço externo falhou
	 * AvisoEmAndamentoException            outra cópia desta mensagem está sendo tratada agora
	 * DataAccessResourceFailureException   sem conexão com o banco
	 * TransientDataAccessException         o banco demorou demais ou desfez por disputa
	 * </pre>
	 * Um SQL escrito errado é outra exceção (BadSqlGrammarException), e vai direto para a fila de erros.
	 *
	 * <p>Ela também é o melhor motivo para guardar. Exemplo com o serviço externo desligado:
	 * <pre>
	 * esta          ResourceAccessException: I/O error on POST request for "https://..."
	 * a causa raiz  ClosedChannelException: null
	 * </pre>
	 */
	private static Throwable falhaPassageira(Throwable erro) {
		for (Throwable e = erro; e != null; e = e.getCause()) {
			if (e instanceof RestClientException || e instanceof AvisoEmAndamentoException
					|| e instanceof DataAccessResourceFailureException || e instanceof TransientDataAccessException) {
				return e;
			}
		}
		return null;
	}

	/**
	 * Insiste até o RabbitMQ confirmar que guardou a cópia.
	 *
	 * <p>Por que não devolver a mensagem para a fila e pronto? Porque uma fila quorum conta as devoluções e, depois de
	 * 20, APAGA a mensagem. Sem pausa, isso levaria menos de um segundo. Segurando aqui, sem ack, ela continua sendo
	 * nossa, e o consumidor para de pegar outras, o que é bom: elas teriam o mesmo problema.
	 */
	private void guardar(Message copia, String fila) {
		for (int tentativa = 1; !filaClient.enviar(copia, fila); tentativa++) {
			if (tentativa == 1) {
				LOG.error("Não consegui guardar a mensagem em {}. Vou insistir a cada {}", fila, filaProperties.pausa());
			}
			try {
				Thread.sleep(filaProperties.pausa());
			}
			catch (InterruptedException desligando) {
				Thread.currentThread().interrupt();
				throw new ImmediateRequeueAmqpException("desligando sem guardar a mensagem", desligando); // volta à fila
			}
		}
	}

	private static int rodada(Message mensagem) {
		return mensagem.getMessageProperties().getHeader(RODADA) instanceof Number numero ? numero.intValue() : 0;
	}

	private static Throwable causaRaiz(Throwable erro) {
		return erro.getCause() == null ? erro : causaRaiz(erro.getCause());
	}

	/** Curto: vai em cada mensagem e aparece no painel. */
	private static String resumo(Throwable causa) {
		String texto = causa.getClass().getSimpleName() + ": " + causa.getMessage();
		return texto.substring(0, Math.min(200, texto.length()));
	}

}
