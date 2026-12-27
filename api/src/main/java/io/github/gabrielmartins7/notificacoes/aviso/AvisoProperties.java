package io.github.gabrielmartins7.notificacoes.aviso;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * As linhas {@code notificacoes.aviso.*} do application.properties.
 *
 * @param reserva por quanto tempo um evento fica com o consumidor que o pegou
 */
@ConfigurationProperties("notificacoes.aviso")
record AvisoProperties(URI url, Duration tempoParaConectar, Duration tempoParaResponder, Duration reserva) {
}
