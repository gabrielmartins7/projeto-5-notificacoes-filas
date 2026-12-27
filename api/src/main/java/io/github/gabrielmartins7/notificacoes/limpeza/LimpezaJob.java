package io.github.gabrielmartins7.notificacoes.limpeza;

import io.github.gabrielmartins7.notificacoes.aviso.AvisoService;
import io.github.gabrielmartins7.notificacoes.falha.FalhaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Apaga o que já não serve. Sem isto, as tabelas {@code aviso} e {@code falha} cresceriam para sempre. */
@Component
@EnableConfigurationProperties(LimpezaProperties.class)
class LimpezaJob {

	private static final Logger LOG = LoggerFactory.getLogger(LimpezaJob.class);

	private final AvisoService avisoService;

	private final FalhaService falhaService;

	private final LimpezaProperties limpezaProperties;

	LimpezaJob(AvisoService avisoService, FalhaService falhaService, LimpezaProperties limpezaProperties) {
		this.avisoService = avisoService;
		this.falhaService = falhaService;
		this.limpezaProperties = limpezaProperties;
	}

	/**
	 * Todo dia às 3h30, meia hora depois da limpeza da carteira. Os campos: segundo, minuto, hora, dia, mês, dia da semana.
	 *
	 * <p>Com duas cópias do serviço, as duas limpam na mesma hora. Não faz mal: a segunda não acha nada.
	 */
	@Scheduled(cron = "0 30 3 * * *")
	void apagarAntigos() {
		int avisos = avisoService.apagarAntigos(limpezaProperties.avisos());
		int falhas = falhaService.apagarReprocessadas(limpezaProperties.falhas());
		LOG.info("Limpeza: {} aviso(s) e {} falha(s) já reprocessada(s) apagado(s)", avisos, falhas);
	}

}
