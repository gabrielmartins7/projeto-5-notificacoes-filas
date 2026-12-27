package io.github.gabrielmartins7.notificacoes.aviso;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Chama o serviço de avisos do desafio do PicPay, que falha em boa parte das vezes, de propósito.
 * <pre>
 * 204   avisou
 * 504   { "status": "error", "message": "The service is not available, try again later" }
 * </pre>
 */
@Component
public class AvisoClient {

	private final RestClient avisoRestClient;

	private final AvisoProperties avisoProperties;

	AvisoClient(RestClient avisoRestClient, AvisoProperties avisoProperties) {
		this.avisoRestClient = avisoRestClient;
		this.avisoProperties = avisoProperties;
	}

	/**
	 * Tenta avisar. Se falhar, espera e tenta de novo, até 3 vezes:
	 * <pre>
	 * tentativa 1: 504, espera ~0,5 s
	 * tentativa 2: 504, espera ~1 s      a espera dobra, para dar tempo de o serviço se recuperar
	 * tentativa 3: 504, espera ~2 s
	 * tentativa 4: 504, lança a exceção para quem chamou
	 * </pre>
	 * {@code @Retryable} já vem no Spring 7: aqui não precisamos do Resilience4j, como na carteira.
	 *
	 * <p>{@code jitter} sorteia um pouco a espera. Sem ele, 1.000 avisos que falharam juntos voltariam juntos.
	 *
	 * <p><b>E o disjuntor, que a carteira tinha?</b> Aqui ele faria mal. Aberto, faz cada chamada falhar na hora, e
	 * os consumidores esvaziariam a fila em segundos, jogando fora aviso por aviso. Com uma fila, o certo é ir
	 * devagar: enquanto os consumidores insistem, as outras mensagens esperam guardadas.
	 */
	@Retryable(maxRetries = 3, delayString = "${notificacoes.aviso.espera}", multiplier = 2, jitterString = "${notificacoes.aviso.sorteio}")
	public void avisar() {
		// Sem corpo: o serviço é público, e não mandamos a ele valor nem usuário, nem mesmo fictícios.
		// O retrieve() lança RestClientException em 4xx, 5xx, tempo esgotado e conexão recusada.
		avisoRestClient.post().uri(avisoProperties.url()).retrieve().toBodilessEntity();
	}

}
