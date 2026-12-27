package io.github.gabrielmartins7.notificacoes.vigia;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * As linhas {@code notificacoes.vigia.*} do application.properties.
 *
 * @param limite acima de quantas mensagens esperando a situação preocupa
 * @param medidasSeguidas quantas medidas acima do limite, uma atrás da outra, até alertar
 */
@ConfigurationProperties("notificacoes.vigia")
record VigiaProperties(long limite, int medidasSeguidas) {
}
