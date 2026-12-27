package io.github.gabrielmartins7.notificacoes.seguranca;

import java.io.IOException;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** Faz o serviço buscar a chave dos tokens na {@link CarteiraFalsa}. */
@TestConfiguration(proxyBeanMethods = false)
public class CarteiraFalsaConfig {

	@Bean
	CarteiraFalsa carteiraFalsa() throws IOException {
		return new CarteiraFalsa();
	}

	@Bean
	DynamicPropertyRegistrar enderecoDaChave(CarteiraFalsa carteiraFalsa) {
		return registro -> registro.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", carteiraFalsa::url);
	}

}
