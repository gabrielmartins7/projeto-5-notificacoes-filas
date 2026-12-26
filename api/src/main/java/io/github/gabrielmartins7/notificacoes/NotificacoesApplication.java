package io.github.gabrielmartins7.notificacoes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Ponto de partida do serviço de notificações.
 *
 * <p>É um programa separado da carteira. Os dois não se chamam: a carteira deixa uma mensagem no RabbitMQ, e este
 * serviço a pega quando puder. Se ele estiver desligado, a mensagem espera, e ninguém deixa de pagar por isso.
 */
@SpringBootApplication
public class NotificacoesApplication {

	public static void main(String[] args) {
		SpringApplication.run(NotificacoesApplication.class, args);
	}

}
