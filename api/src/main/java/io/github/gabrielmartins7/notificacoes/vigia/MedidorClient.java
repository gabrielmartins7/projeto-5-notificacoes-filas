package io.github.gabrielmartins7.notificacoes.vigia;

/**
 * Pergunta a um broker quantas mensagens ainda esperam por nós. Cada broker tem o seu: {@link MedidorRabbitClient} e
 * {@link MedidorKafkaClient}. O {@link FilaCrescendoJob} usa os dois sem saber a diferença.
 */
interface MedidorClient {

	/** Para o log. Exemplo: {@code "RabbitMQ"}. */
	String broker();

	/** Quantas ainda não foram tratadas, contando as que falharam e esperam a próxima tentativa. */
	long esperando() throws Exception;

}
