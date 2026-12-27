package io.github.gabrielmartins7.notificacoes.limpeza;

import java.time.Duration;

import io.github.gabrielmartins7.notificacoes.kafka.KafkaConfig;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * As linhas {@code notificacoes.limpeza.*} do application.properties.
 *
 * @param avisos por quanto tempo lembrar um evento já avisado
 * @param falhas por quanto tempo guardar uma falha já reprocessada
 */
@ConfigurationProperties("notificacoes.limpeza")
record LimpezaProperties(Duration avisos, Duration falhas) {

	/**
	 * A memória tem que durar MAIS do que as mensagens. Exemplo com os números trocados, memória de 3 dias:
	 * <pre>
	 * dia 1   transferência 41 avisada
	 * dia 4   a limpeza apaga a linha da 41
	 * dia 5   alguém relê o tópico, que guarda 7 dias. A 41 parece nova, e a pessoa é avisada de novo
	 * </pre>
	 * Com esse ajuste errado, o serviço nem liga. Melhor agora do que descobrir pelos clientes.
	 */
	LimpezaProperties {
		if (avisos.compareTo(KafkaConfig.GUARDAR_POR) <= 0) {
			throw new IllegalArgumentException("notificacoes.limpeza.avisos (" + avisos.toDays()
					+ " dias) tem que ser maior que o tempo do tópico no Kafka (" + KafkaConfig.GUARDAR_POR.toDays()
					+ " dias)");
		}
	}

}
