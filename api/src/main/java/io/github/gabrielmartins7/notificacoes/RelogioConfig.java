package io.github.gabrielmartins7.notificacoes;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** O relógio vem de fora das classes: um teste pode trocá-lo por um parado. */
@Configuration
class RelogioConfig {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
