package io.github.gabrielmartins7.notificacoes.kafka;

import io.github.gabrielmartins7.notificacoes.aviso.AvisoService;
import io.github.gabrielmartins7.notificacoes.transferencia.TransferenciaFeitaEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * O mesmo trabalho do AvisoDeRecebimentoListener, com as mensagens vindas do Kafka. A regra "um evento, um aviso" está no
 * {@link AvisoService}, que não sabe de onde a mensagem veio.
 */
@Component
class AvisoKafkaListener {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoKafkaListener.class);

	private final AvisoService avisoService;

	private final JsonMapper jsonMapper;

	AvisoKafkaListener(AvisoService avisoService, JsonMapper jsonMapper) {
		this.avisoService = avisoService;
		this.jsonMapper = jsonMapper;
	}

	/**
	 * Quando termina sem erro, o Spring anota o offset: "o grupo notificacoes leu até aqui, nesta partição".
	 * <pre>
	 * RabbitMQ   ack da mensagem 57              "esta, pode apagar"
	 * Kafka      offset 58 na partição 1         "tudo antes da 58 está feito"; nada é apagado
	 * </pre>
	 * Se o serviço cair antes de anotar, relê a partir do último anotado: também é "pelo menos uma vez".
	 *
	 * <p>Os tópicos de nova tentativa também chegam aqui: o Spring cria os leitores deles sozinho, a partir deste. Com o
	 * grupo escrito na anotação, cada um ganha o seu, como {@code notificacoes-retry-30000}. Se ele estivesse só no
	 * application.properties, todos usariam o mesmo grupo, e mexer em um pararia os outros.
	 */
	@KafkaListener(topics = KafkaConfig.TOPICO, groupId = KafkaConfig.GRUPO)
	void aoReceber(ConsumerRecord<String, byte[]> mensagem) {
		// Lemos o JSON aqui dentro: quebrado, dá erro neste método, e a mensagem segue o caminho das falhas.
		TransferenciaFeitaEvent evento = jsonMapper.readValue(mensagem.value(), TransferenciaFeitaEvent.class);
		LOG.info("Transferência {} recebida de {} (partição {}, offset {})", evento.transferenciaId(),
				mensagem.topic(), mensagem.partition(), mensagem.offset());
		if (avisoService.avisarUmaVez(evento.eventoId(), evento.transferenciaId(), evento.recebedorId())) {
			LOG.info("Aviso da transferência {} enviado", evento.transferenciaId());
		}
		else {
			LOG.info("Transferência {} já tinha sido avisada. Mensagem repetida ignorada", evento.transferenciaId());
		}
	}

}
