package io.github.gabrielmartins7.notificacoes.aviso;

/**
 * Quem leva o aviso até a pessoa. A linha {@code notificacoes.aviso.canal} escolhe qual existe:
 * <pre>
 * desafio   {@link AvisoDesafioClient}   o serviço do desafio do PicPay
 * celular   {@link AvisoCelularClient}   notificação no celular, pelo Firebase
 * </pre>
 * O {@link AvisoService} só conhece esta interface. Por isso o "um evento, um aviso", as esperas e a fila de erros
 * valem para os dois sem mudar uma linha.
 */
interface AvisoClient {

	/**
	 * Termina sem erro = avisado.
	 *
	 * @throws AvisoRecusadoException se repetir não adianta. Qualquer outra exceção quer dizer "tente mais tarde"
	 */
	void avisar(long recebedorId, long transferenciaId);

}
