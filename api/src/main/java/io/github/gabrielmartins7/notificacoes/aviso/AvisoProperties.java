package io.github.gabrielmartins7.notificacoes.aviso;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** As linhas {@code notificacoes.aviso.*} do application.properties. */
@ConfigurationProperties("notificacoes.aviso")
record AvisoProperties(URI url, Duration tempoParaConectar, Duration tempoParaResponder) {
}
