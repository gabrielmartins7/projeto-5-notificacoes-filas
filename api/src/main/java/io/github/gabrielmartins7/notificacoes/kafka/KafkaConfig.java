package io.github.gabrielmartins7.notificacoes.kafka;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;

import io.github.gabrielmartins7.notificacoes.transferencia.FalhaNoAvisoHandler;
import io.github.gabrielmartins7.notificacoes.transferencia.FilaProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.RecordInterceptor;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationBuilder;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.BackOffExecution;

/**
 * As peças do Kafka. Compare com a FilaConfig, do RabbitMQ:
 * <pre>
 * RabbitMQ   FILA     a mensagem é entregue e APAGADA. Como uma pilha de tarefas: feita, sai da pilha
 * Kafka      TÓPICO   a mensagem é lida e CONTINUA lá. Como um caderno: cada leitor tem o seu marcador de página
 * </pre>
 *
 * O tópico é dividido em <b>partições</b>, que são cadernos separados. A posição de uma mensagem no caderno é o
 * <b>offset</b>. O "marcador de página" é o offset que o Kafka guarda para cada <b>grupo</b>:
 * <pre>
 *                     offset  0  1  2  3  4  5
 * partição 0                  a  b  c  d  e  f
 *                                   ^        ^
 *                    grupo antifraude        grupo notificacoes     cada um no seu ritmo, sem atrapalhar o outro
 * </pre>
 */
@Configuration
public class KafkaConfig {

	public static final String TOPICO = "carteira.transferencia.feita";

	/**
	 * O grupo é a identidade de quem lê:
	 * <pre>
	 * duas cópias deste serviço, mesmo grupo   dividem as mensagens
	 * um antifraude, com outro grupo           recebe todas também, no ritmo dele
	 * </pre>
	 */
	public static final String GRUPO = "notificacoes";

	/** Os nomes que a carteira usa no envelope da mensagem. */
	public static final String EVENTO_ID = "eventoId";

	public static final String RASTREIO_ID = "rastreioId";

	/** O mesmo nome está no {@code logging.pattern.correlation} do application.properties. */
	private static final String CHAVE_DO_LOG = "rastreioId";

	/** Por quanto tempo a mensagem fica no tópico, lida ou não. A limpeza dos avisos depende deste número. */
	public static final Duration GUARDAR_POR = Duration.ofDays(7);

	/** Quantas podem ser lidas ao mesmo tempo por um grupo. Aumentar depois muda a partição de cada chave. */
	private static final int PARTICOES = 3;

	/**
	 * O Spring cria o tópico ao ligar, se ainda não existir. A carteira só escreve nele.
	 *
	 * <p>As mensagens são apagadas depois de 7 dias, lidas ou não. É o oposto da fila, que guarda até alguém tratar: um
	 * serviço parado por 8 dias PERDE mensagens.
	 */
	@Bean
	NewTopic transferenciaFeitaTopico() {
		return TopicBuilder.name(TOPICO)
			.partitions(PARTICOES)
			.replicas(1) // uma cópia só, porque há um servidor só. Em produção, 3
			.config(TopicConfig.RETENTION_MS_CONFIG, Long.toString(GUARDAR_POR.toMillis()))
			.build();
	}

	/**
	 * Novas tentativas e erros, com as mesmas esperas do RabbitMQ. DLT = dead letter topic, o tópico de erros.
	 *
	 * <p><b>Por que não tentar de novo ali mesmo?</b> Uma partição é lida em ordem: parar 30 minutos na mensagem 5
	 * seguraria a 6, a 7 e todas as outras. Então o Spring copia a que falhou para outro tópico e segue em frente:
	 * <pre>
	 * carteira.transferencia.feita                  falhou
	 *   └─ ...-retry-30000                          30 s depois, tenta. Falhou
	 *        └─ ...-retry-300000                    5 min depois
	 *             └─ ...-retry-1800000              30 min depois
	 *                  └─ ...-dlt                   desiste: vai para a tabela falha. É a "fila de erros" daqui
	 * </pre>
	 * O preço é a ordem: a mensagem 6 é tratada antes da 5. Para avisos, não faz mal. Num extrato, faria.
	 *
	 * <p>Só repete o que está em {@code PASSAGEIRAS}. O resto, como um JSON quebrado, vai direto para o último.
	 */
	@Bean
	RetryTopicConfiguration retentativas(KafkaTemplate<?, ?> kafkaTemplate, FilaProperties filaProperties) {
		return RetryTopicConfigurationBuilder.newInstance()
			.includeTopic(TOPICO)
			.maxAttempts(filaProperties.esperas().size() + 1) // a primeira vez, mais uma para cada espera
			.customBackoff(esperas(filaProperties))
			.autoCreateTopicsWith(PARTICOES, (short) 1)
			.retryOn(FalhaNoAvisoHandler.PASSAGEIRAS)
			.traversingCauses() // procura também dentro do erro: o Spring embrulha o nosso em outro
			.dltHandlerMethod("falhaKafkaListener", "aoReceber")
			.create(kafkaTemplate);
	}

	/** O Spring pergunta "quanto esperar agora?" uma vez para cada tentativa, e aqui respondemos com a nossa lista. */
	private static BackOff esperas(FilaProperties filaProperties) {
		return () -> {
			Iterator<Duration> esperas = filaProperties.esperas().iterator();
			return () -> esperas.hasNext() ? esperas.next().toMillis() : BackOffExecution.STOP;
		};
	}

	/** O mesmo que o RastreioConfig faz no RabbitMQ: o número do pedido HTTP aparece em cada linha do log. */
	@Bean
	RecordInterceptor<Object, Object> rastreioInterceptor() {
		return (mensagem, consumidor) -> {
			Header rastreioId = mensagem.headers().lastHeader(RASTREIO_ID);
			if (rastreioId == null) {
				MDC.remove(CHAVE_DO_LOG); // a thread é reaproveitada: senão, ficaria o da mensagem anterior
			}
			else {
				MDC.put(CHAVE_DO_LOG, new String(rastreioId.value(), StandardCharsets.UTF_8));
			}
			return mensagem;
		};
	}

	/** Quando um envio falha, o padrão do Spring escreve a mensagem inteira no log, com valor e ids. Este não. */
	@Bean
	ProducerListener<Object, Object> semConteudoNoLog() {
		return new ProducerListener<>() { };
	}

}
