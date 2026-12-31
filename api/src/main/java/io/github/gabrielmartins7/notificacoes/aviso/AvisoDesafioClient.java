package io.github.gabrielmartins7.notificacoes.aviso;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Chama o serviço de avisos do desafio do PicPay, que falha em boa parte das vezes, de propósito.
 * <pre>
 * 204   avisou
 * 504   { "status": "error", "message": "The service is not available, try again later" }
 * </pre>
 */
@Component
@ConditionalOnProperty(name = "notificacoes.aviso.canal", havingValue = "desafio", matchIfMissing = true)
class AvisoDesafioClient implements AvisoClient {

	private final RestClient avisoRestClient;

	private final AvisoProperties avisoProperties;

	AvisoDesafioClient(RestClient avisoRestClient, AvisoProperties avisoProperties) {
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
	@Override
	@Retryable(excludes = AvisoRecusadoException.class, maxRetries = 3, multiplier = 2,
			delayString = "${notificacoes.aviso.espera}", jitterString = "${notificacoes.aviso.sorteio}")
	public void avisar(long recebedorId, long transferenciaId) {
		// Sem corpo: o serviço é público, e não mandamos a ele valor nem usuário, nem mesmo fictícios.
		// O retrieve() lança RestClientException em 4xx, 5xx, tempo esgotado e conexão recusada.
		try {
			avisoRestClient.post().uri(avisoProperties.url()).retrieve().toBodilessEntity();
		}
		catch (HttpClientErrorException recusa) { // 4xx = "o erro é seu". Exemplos: 400, 401, 404
			// Dois 4xx são passageiros: 408 (demorou) e 429 (pedidos demais, o mesmo da esteira).
			if (recusa.getStatusCode().value() == 408 || recusa.getStatusCode().value() == 429) {
				throw recusa;
			}
			throw new AvisoRecusadoException("o serviço de avisos recusou: " + recusa.getStatusCode());
		}
	}

}
