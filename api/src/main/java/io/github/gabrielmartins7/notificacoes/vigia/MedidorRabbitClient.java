package io.github.gabrielmartins7.notificacoes.vigia;

import java.util.Collection;
import java.util.stream.Stream;

import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.stereotype.Component;

/**
 * No RabbitMQ é só perguntar o tamanho de cada fila: o que foi tratado já não está lá.
 *
 * <p><b>Por que somar as filas de espera?</b> Com o serviço externo fora do ar, a fila principal continua VAZIA, porque
 * cada mensagem falha e vai para a espera. Exemplo, com 500 avisos parados:
 * <pre>
 * principal   0       olhando só esta, pareceria tudo bem
 * espera-30s  500
 * </pre>
 */
@Component
class MedidorRabbitClient implements MedidorClient {

	private final AmqpAdmin amqpAdmin;

	/** Todas as filas que a FilaConfig cria: a principal, as de espera e a de erros. */
	private final Collection<String> filas;

	MedidorRabbitClient(AmqpAdmin amqpAdmin, Collection<Queue> filasSoltas, Collection<Declarables> filasAgrupadas) {
		this.amqpAdmin = amqpAdmin;
		this.filas = Stream
			.concat(filasSoltas.stream(),
					filasAgrupadas.stream().flatMap(grupo -> grupo.getDeclarablesByType(Queue.class).stream()))
			.map(Queue::getName)
			.toList();
	}

	@Override
	public String broker() {
		return "RabbitMQ";
	}

	@Override
	public long esperando() {
		long total = 0;
		for (String fila : filas) {
			QueueInformation situacao = amqpAdmin.getQueueInfo(fila);
			if (situacao == null) {
				throw new IllegalStateException("a fila " + fila + " não existe");
			}
			total += situacao.getMessageCount();
		}
		return total;
	}

}
