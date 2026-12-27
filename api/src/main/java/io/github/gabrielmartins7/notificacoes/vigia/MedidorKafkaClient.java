package io.github.gabrielmartins7.notificacoes.vigia;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.ListOffsetsResult.ListOffsetsResultInfo;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;

import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * No Kafka, o tamanho do tópico não diz nada: as mensagens continuam lá depois de lidas. O que interessa é a distância
 * entre o fim do tópico e o ponto em que o nosso grupo parou. Ela se chama <b>lag</b> (atraso):
 * <pre>
 * offset        0  1  2  3  4  5  6  7
 *               a  b  c  d  e  f  g         fim = 7 (onde entrará a próxima)
 *                        ^
 *                        o grupo leu até a "c", e a próxima é a 3        lag = 7 - 3 = 4
 * </pre>
 */
@Component
class MedidorKafkaClient implements MedidorClient {

	private static final int TEMPO_LIMITE_MS = 5000;

	private final KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

	private final KafkaAdmin kafkaAdmin;

	MedidorKafkaClient(KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry, KafkaAdmin kafkaAdmin) {
		this.kafkaListenerEndpointRegistry = kafkaListenerEndpointRegistry;
		this.kafkaAdmin = kafkaAdmin;
	}

	@Override
	public String broker() {
		return "Kafka";
	}

	/** Os leitores são o do tópico principal, um para cada tópico de nova tentativa e o do tópico de erros. */
	@Override
	public long esperando() throws Exception {
		Map<String, Object> ajustes = new HashMap<>(kafkaAdmin.getConfigurationProperties());
		// O padrão é insistir por 60 s. Com o Kafka fora, queremos saber logo.
		ajustes.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, TEMPO_LIMITE_MS);
		ajustes.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, TEMPO_LIMITE_MS);
		// Uma conexão nova a cada medida. Custa pouco a cada 30 s, e não sobra nada para fechar depois.
		try (Admin admin = Admin.create(ajustes)) {
			long total = 0;
			for (MessageListenerContainer leitor : kafkaListenerEndpointRegistry.getListenerContainers()) {
				total += atraso(admin, leitor.getGroupId(), leitor.getContainerProperties().getTopics());
			}
			return total;
		}
	}

	private static long atraso(Admin admin, String grupo, String[] topicos) throws Exception {
		Map<TopicPartition, OffsetAndMetadata> lidos = admin.listConsumerGroupOffsets(grupo)
			.partitionsToOffsetAndMetadata()
			.get();
		var particoes = admin.describeTopics(List.of(topicos)).allTopicNames().get().values().stream()
			.flatMap(topico -> topico.partitions()
				.stream()
				.map(particao -> new TopicPartition(topico.name(), particao.partition())))
			.toList();
		var inicios = offsets(admin, particoes, OffsetSpec.earliest());
		var fins = offsets(admin, particoes, OffsetSpec.latest());

		long atraso = 0;
		for (TopicPartition particao : particoes) {
			OffsetAndMetadata lido = lidos.get(particao); // nulo = o grupo ainda não leu nada desta partição
			long inicio = inicios.get(particao).offset(); // não é sempre 0: o que passou de 7 dias foi apagado
			long proxima = lido == null ? inicio : Math.max(lido.offset(), inicio);
			atraso += fins.get(particao).offset() - proxima;
		}
		return atraso;
	}

	private static Map<TopicPartition, ListOffsetsResultInfo> offsets(Admin admin,
			List<TopicPartition> particoes, OffsetSpec qual) throws Exception {
		return admin.listOffsets(particoes.stream().collect(Collectors.toMap(Function.identity(), particao -> qual)))
			.all()
			.get();
	}

}
