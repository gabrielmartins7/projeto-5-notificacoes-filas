package io.github.gabrielmartins7.notificacoes.vigia;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * O vigia: mede de tempos em tempos quantas mensagens esperam, e alerta quando são demais.
 *
 * <p><b>Por que é preciso?</b> Fila esconde problema. Com o serviço externo fora do ar, ninguém recebe erro: quem paga
 * não percebe, nada quebra, e os avisos só atrasam. Sem alerta, quem descobre é o cliente, horas depois.
 *
 * <p><b>Alertar demais é tão ruim quanto não alertar</b>: quem recebe 100 alertas por dia para de ler. Por isso:
 * <pre>
 * medidas    20   350   40              nada: foi um pico, e a fila deu conta sozinha
 * medidas    20   350   420             ALERTA na segunda seguida acima de 100
 * medidas    350  420   600   700       nada mais: o alerta já foi dado
 * medidas    700  90                    "voltou ao normal", e o próximo problema alerta de novo
 * </pre>
 *
 * <p>Aqui o alerta é uma linha de log. Quem avisa uma pessoa, por e-mail ou chat, é outra ferramenta, no projeto 10.
 *
 * <p><b>O que ele não vê:</b> eventos que nem saíram da carteira. Com o broker fora, eles esperam no outbox, e o alerta é
 * do publicador, no log de lá.
 */
@Component
@ConditionalOnBooleanProperty("notificacoes.vigia.ligado")
@EnableConfigurationProperties(VigiaProperties.class)
class FilaCrescendoJob {

	private static final Logger LOG = LoggerFactory.getLogger(FilaCrescendoJob.class);

	private final List<MedidorClient> medidorClients;

	private final VigiaProperties vigiaProperties;

	/** Para cada broker, quantas medidas seguidas acima do limite. Só uma thread mexe aqui, uma rodada por vez. */
	private final Map<String, Integer> acimaDoLimite = new HashMap<>();

	/** Para cada broker que não respondeu, {@code true}. Assim o log diz isso uma vez só. */
	private final Map<String, Boolean> semResposta = new HashMap<>();

	/** Recebe TODOS os {@code MedidorClient}: o Spring monta a lista. Um terceiro broker entraria sem mudar esta classe. */
	FilaCrescendoJob(List<MedidorClient> medidorClients, VigiaProperties vigiaProperties) {
		this.medidorClients = medidorClients;
		this.vigiaProperties = vigiaProperties;
	}

	@Scheduled(fixedDelayString = "${notificacoes.vigia.intervalo}")
	void medir() {
		for (MedidorClient medidorClient : medidorClients) {
			String broker = medidorClient.broker();
			try {
				avaliar(broker, medidorClient.esperando());
				semResposta.remove(broker);
			}
			catch (InterruptedException desligando) {
				Thread.currentThread().interrupt();
				return;
			}
			catch (Exception erro) { // com um broker fora, o outro continua sendo medido
				if (semResposta.put(broker, true) == null) {
					LOG.warn("Não consigo medir o {}. Motivo: {}", broker, erro.toString());
				}
			}
		}
	}

	private void avaliar(String broker, long esperando) {
		int antes = acimaDoLimite.getOrDefault(broker, 0);
		if (esperando <= vigiaProperties.limite()) {
			acimaDoLimite.remove(broker);
			if (antes >= vigiaProperties.medidasSeguidas()) {
				LOG.info("Fila do {} voltou ao normal: {} mensagem(ns) esperando", broker, esperando);
			}
			return;
		}
		acimaDoLimite.put(broker, antes + 1);
		if (antes + 1 == vigiaProperties.medidasSeguidas()) { // "==", e não ">=": alerta uma vez
			LOG.error("ALERTA: fila do {} crescendo, com {} mensagens esperando (limite {})", broker, esperando,
					vigiaProperties.limite());
		}
	}

}
