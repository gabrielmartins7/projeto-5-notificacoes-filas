package io.github.gabrielmartins7.notificacoes;

import io.github.gabrielmartins7.notificacoes.aviso.AvisadorFalsoConfig;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Sobe um RabbitMQ de verdade, num container descartável, para os testes.
 *
 * <p><b>Por que não simular com um mock?</b> O que importa aqui é o que o RabbitMQ faz: guardar, devolver, entregar
 * de novo. Um mock só repetiria o que nós achamos que ele faz.
 *
 * <p>A porta é sorteada, então não há conflito com o seu, na 5672.
 */
@Import(AvisadorFalsoConfig.class) // quem usa esta configuração nunca chama o serviço de avisos da internet
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/** {@code @ServiceConnection} lê endereço, usuário e senha do container e configura a conexão. */
	@Bean
	@ServiceConnection
	RabbitMQContainer rabbitContainer() {
		return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4.4-management")); // a mesma do compose.yaml
	}

}
