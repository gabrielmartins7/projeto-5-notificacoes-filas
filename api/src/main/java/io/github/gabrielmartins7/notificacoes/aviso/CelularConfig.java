package io.github.gabrielmartins7.notificacoes.aviso;

import java.io.IOException;
import java.util.List;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Só existe com {@code notificacoes.aviso.canal=celular}: nos outros casos, ninguém precisa ter a chave. */
@Configuration
@ConditionalOnProperty(name = "notificacoes.aviso.canal", havingValue = "celular")
@EnableConfigurationProperties(CelularProperties.class)
class CelularConfig {

	/** O que pedimos ao Google: só mandar avisos. Mesmo que a chave possa mais, o token daqui não pode. */
	private static final String SO_AVISOS = "https://www.googleapis.com/auth/firebase.messaging";

	/**
	 * A <b>conta de serviço</b> é o "usuário" de um programa. A chave dela é um arquivo JSON que o Firebase gera uma vez.
	 *
	 * <p><b>É um segredo de verdade</b>, ao contrário do google-services.json do app: quem a tiver manda avisos em nosso
	 * nome para todos os celulares. Fica fora do projeto, e a variável GOOGLE_APPLICATION_CREDENTIALS diz onde.
	 *
	 * <p>Sem ela, o serviço nem liga. É melhor do que ligar e descobrir na primeira transferência.
	 */
	@Bean
	ServiceAccountCredentials contaDeServico() throws IOException {
		if (GoogleCredentials.getApplicationDefault() instanceof ServiceAccountCredentials contaDeServico) {
			return (ServiceAccountCredentials) contaDeServico.createScoped(List.of(SO_AVISOS));
		}
		throw new IllegalStateException(
				"GOOGLE_APPLICATION_CREDENTIALS tem que apontar para a chave de uma conta de serviço do Firebase");
	}

}
