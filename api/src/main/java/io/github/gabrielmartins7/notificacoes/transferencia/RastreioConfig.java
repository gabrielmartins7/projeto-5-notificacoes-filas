package io.github.gabrielmartins7.notificacoes.transferencia;

import org.slf4j.MDC;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Continua o rastreio que começou na carteira. O número do pedido HTTP vem no {@code correlation_id} da mensagem, o
 * "código de rastreio" do envelope, e passa a aparecer em cada linha do log daqui:
 * <pre>
 * carteira      [f3a1...] Transferência 42 feita
 * notificações  [f3a1...] Transferência 42 recebida da fila
 * notificações  [f3a1...] Mensagem ... foi para ....espera-30s
 * notificações  [f3a1...] Aviso da transferência 42 enviado          30 segundos depois, com o mesmo número
 * </pre>
 * As filas de espera e a de erros recebem uma cópia da mensagem com o envelope inteiro, e o número vai junto.
 */
@Configuration
class RastreioConfig {

	/** O mesmo nome está no {@code logging.pattern.correlation} do application.properties. */
	private static final String CHAVE = "rastreioId";

	/**
	 * <p><b>Por que aqui, e não no listener?</b> Este passo roda assim que a mensagem chega, antes de ler o JSON. Assim
	 * até a linha do {@link FalhaNoAvisoHandler} sobre um JSON quebrado, que nunca chega ao listener, tem o número.
	 */
	@Bean
	ContainerCustomizer<SimpleMessageListenerContainer> rastreioCustomizer() {
		return container -> container.addAfterReceivePostProcessors(RastreioConfig::anotarNoLog);
	}

	/**
	 * MDC = um bloco de notas da thread, que o log imprime em cada linha. A thread é a mesma de uma mensagem para outra,
	 * então o valor é sempre trocado, mesmo quando não há número: senão, ela mostraria o da mensagem anterior.
	 */
	private static Message anotarNoLog(Message mensagem) {
		String rastreioId = mensagem.getMessageProperties().getCorrelationId();
		if (rastreioId == null) {
			MDC.remove(CHAVE);
		}
		else {
			MDC.put(CHAVE, rastreioId);
		}
		return mensagem;
	}

}
