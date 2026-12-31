package io.github.gabrielmartins7.notificacoes.aviso;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import com.google.auth.oauth2.ServiceAccountCredentials;
import io.github.gabrielmartins7.notificacoes.aparelho.AparelhoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Manda a notificação para o celular de quem recebeu, pelo Firebase (FCM). Um pedido por celular:
 * <pre>
 * POST https://fcm.googleapis.com/v1/projects/carteira-estudo/messages:send
 * Authorization: Bearer &lt;token do Google, e não da carteira&gt;
 *
 * { "message": { "fid": "cXyz...", "notification": { "title": "Carteira", "body": "Você recebeu..." } } }
 * </pre>
 */
@Component
@ConditionalOnProperty(name = "notificacoes.aviso.canal", havingValue = "celular")
class AvisoCelularClient implements AvisoClient {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoCelularClient.class);

	private final RestClient avisoRestClient;

	private final ServiceAccountCredentials contaDeServico;

	private final CelularProperties celularProperties;

	private final AparelhoService aparelhoService;

	AvisoCelularClient(RestClient avisoRestClient, ServiceAccountCredentials contaDeServico,
			CelularProperties celularProperties, AparelhoService aparelhoService) {
		this.avisoRestClient = avisoRestClient;
		this.contaDeServico = contaDeServico;
		this.celularProperties = celularProperties;
		this.aparelhoService = aparelhoService;
	}

	/**
	 * Avisa todos os celulares da pessoa. Basta UM receber para ela estar avisada:
	 * <pre>
	 * um recebeu, o outro falhou        avisada. Tentar de novo repetiria o aviso no primeiro
	 * nenhum recebeu, falha passageira  exceção: o @Retryable insiste e, depois, a mensagem vai para a espera
	 * nenhum recebeu, todos recusados   AvisoRecusadoException: fila de erros
	 * ela não tem celular registrado    termina sem erro: não há o que fazer, e esperar não muda isso
	 * </pre>
	 */
	@Override
	@Retryable(excludes = AvisoRecusadoException.class, maxRetries = 3, multiplier = 2,
			delayString = "${notificacoes.aviso.espera}", jitterString = "${notificacoes.aviso.sorteio}")
	public void avisar(long recebedorId, long transferenciaId) {
		int recebidos = 0;
		RuntimeException passageira = null;
		RuntimeException recusa = null;

		for (String fid : aparelhoService.buscarFids(recebedorId)) {
			try {
				if (enviar(fid, transferenciaId)) {
					recebidos++;
				}
			}
			catch (AvisoRecusadoException recusado) {
				recusa = recusado;
			}
			catch (RuntimeException falha) {
				passageira = falha;
			}
		}

		if (recebidos == 0 && passageira != null) {
			throw passageira;
		}
		if (recebidos == 0 && recusa != null) {
			throw recusa;
		}
		LOG.info("Transferência {}: aviso entregue ao Firebase para {} celular(es)", transferenciaId, recebidos);
	}

	/** Devolve {@code false} se o app não está mais naquele celular. */
	private boolean enviar(String fid, long transferenciaId) {
		try {
			avisoRestClient.post()
				.uri(celularProperties.url() + "/v1/projects/{projeto}/messages:send", contaDeServico.getProjectId())
				.headers(cabecalhos -> cabecalhos.setBearerAuth(tokenDoGoogle()))
				.body(mensagem(fid, transferenciaId))
				.retrieve()
				.toBodilessEntity();
			return true;
		}
		catch (HttpClientErrorException erro) {
			int status = erro.getStatusCode().value();
			// O app foi desinstalado, ou o Firebase trocou o endereço. O app registra o novo quando abrir.
			if (status == 404 && erro.getResponseBodyAsString().contains("UNREGISTERED")) {
				aparelhoService.esquecer(fid);
				return false;
			}
			if (status == 408 || status == 429) { // passageiros, como no AvisoDesafioClient
				throw erro;
			}
			// 400 = mensagem com defeito; 401 e 403 = a chave não serve ou é de outro projeto do Firebase.
			throw new AvisoRecusadoException("o Firebase recusou: " + erro.getStatusCode());
		}
	}

	/**
	 * <b>O texto não tem valor nem nome.</b> A notificação aparece com a tela bloqueada, para quem estiver perto, e passa
	 * pelos servidores do Google. Quem quiser saber quanto foi abre o app, que pede ao servidor com o login dela.
	 */
	private Map<String, Object> mensagem(String fid, long transferenciaId) {
		return Map.of("message", Map.of(
				"fid", fid,
				"notification", Map.of("title", "Carteira", "body", "Você recebeu uma transferência"),
				"android", Map.of(
						"priority", "HIGH", // acorda o celular. Com NORMAL, poderia esperar vários minutos
						"ttl", celularProperties.validade().toSeconds() + "s",
						// Se o mesmo aviso sair duas vezes, o segundo SUBSTITUI o primeiro, em vez de aparecer outro.
						"notification", Map.of("tag", "transferencia-" + transferenciaId))));
	}

	/** O token do Google vale 1 hora. {@code refreshIfExpired} só vai à internet quando ele está para vencer. */
	private String tokenDoGoogle() {
		try {
			contaDeServico.refreshIfExpired();
			return contaDeServico.getAccessToken().getTokenValue();
		}
		catch (IOException falha) {
			throw new UncheckedIOException("o Google não deu o token para enviar avisos", falha);
		}
	}

}
