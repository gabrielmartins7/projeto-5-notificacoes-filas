package io.github.gabrielmartins7.notificacoes.falha;

import io.github.gabrielmartins7.notificacoes.transferencia.FilaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

/** Grava a falha na tabela, venha ela do RabbitMQ ou do Kafka. */
@Service
class GuardarFalhaService {

	private static final Logger LOG = LoggerFactory.getLogger(GuardarFalhaService.class);

	private final FalhaRepository falhaRepository;

	private final FilaProperties filaProperties;

	GuardarFalhaService(FalhaRepository falhaRepository, FilaProperties filaProperties) {
		this.falhaRepository = falhaRepository;
		this.filaProperties = filaProperties;
	}

	/**
	 * Insiste até conseguir. O banco fora pode ser justamente o motivo da falha, e daqui a mensagem não tem mais para onde
	 * ir. Enquanto este método não termina, ela continua guardada no broker.
	 *
	 * @throws InterruptedException se o serviço estiver desligando
	 */
	void guardar(FalhaDomain falha) throws InterruptedException {
		for (int tentativa = 1; !guardou(falha, tentativa); tentativa++) {
			Thread.sleep(filaProperties.pausa());
		}
		LOG.warn("Falha guardada para alguém olhar. Motivo: {}", falha.motivo());
	}

	private boolean guardou(FalhaDomain falha, int tentativa) {
		try {
			falhaRepository.guardar(falha);
			return true;
		}
		catch (RuntimeException erro) {
			if (tentativa == 1) {
				LOG.error("Não consegui gravar a falha no banco. Vou insistir a cada {}", filaProperties.pausa(), erro);
			}
			return false;
		}
	}

}
