package io.github.gabrielmartins7.notificacoes.aviso;

import java.io.IOException;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** Troca o serviço de avisos da internet pelo falso em todos os testes. */
@TestConfiguration(proxyBeanMethods = false)
public class AvisadorFalsoConfig {

	@Bean
	AvisadorFalso avisadorFalso() throws IOException {
		return new AvisadorFalso();
	}

	@Bean
	DynamicPropertyRegistrar enderecoDoAvisador(AvisadorFalso avisadorFalso) {
		return registro -> registro.add("notificacoes.aviso.url", avisadorFalso::url);
	}

}
