package io.github.gabrielmartins7.notificacoes.aviso;

import java.net.http.HttpClient;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.web.client.RestClient;

/** {@code @EnableResilientMethods} liga o {@code @Retryable}. Sem ela, a anotação é ignorada em silêncio. */
@Configuration
@EnableResilientMethods
@EnableConfigurationProperties(AvisoProperties.class)
class AvisoConfig {

	/**
	 * Cliente HTTP com limite de tempo. O padrão é esperar PARA SEMPRE: se o serviço externo travasse, cada
	 * mensagem prenderia um consumidor, e com os 4 presos a fila pararia inteira.
	 */
	@Bean
	RestClient avisoRestClient(AvisoProperties avisoProperties) {
		HttpClient httpClient = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(avisoProperties.tempoParaConectar())
			.build();
		JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(httpClient);
		fabrica.setReadTimeout(avisoProperties.tempoParaResponder());
		return RestClient.builder().requestFactory(fabrica).build();
	}

}
