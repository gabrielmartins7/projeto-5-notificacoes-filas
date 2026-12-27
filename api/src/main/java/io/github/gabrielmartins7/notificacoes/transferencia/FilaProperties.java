package io.github.gabrielmartins7.notificacoes.transferencia;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** As linhas {@code notificacoes.fila.*} do application.properties. */
@ConfigurationProperties("notificacoes.fila")
public record FilaProperties(List<Duration> esperas, Duration tempoParaConfirmar, Duration pausa) {
}
