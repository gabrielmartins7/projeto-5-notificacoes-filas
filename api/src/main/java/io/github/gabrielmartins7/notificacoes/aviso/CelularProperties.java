package io.github.gabrielmartins7.notificacoes.aviso;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * As linhas {@code notificacoes.celular.*} do application.properties.
 *
 * @param url o endereço do Firebase. Só os testes trocam
 * @param validade por quanto tempo o Firebase tenta entregar a um celular desligado
 */
@ConfigurationProperties("notificacoes.celular")
record CelularProperties(String url, Duration validade) {
}
