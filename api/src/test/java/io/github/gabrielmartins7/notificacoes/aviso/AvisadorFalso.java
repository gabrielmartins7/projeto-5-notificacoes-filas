package io.github.gabrielmartins7.notificacoes.aviso;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntUnaryOperator;

import com.sun.net.httpserver.HttpServer;

/**
 * O serviço de avisos de mentira, dentro do próprio teste. O de verdade sorteia a resposta e depende da internet.
 *
 * <p>É um servidor HTTP de verdade, já incluído no Java: assim o limite de tempo e as novas tentativas são testados
 * de fato.
 */
public class AvisadorFalso {

	private final HttpServer servidor;

	/** Quantas chamadas chegaram desde o último {@link #voltarAoNormal()}. */
	public final AtomicInteger chamadas = new AtomicInteger();

	// volatile: o teste muda numa thread, e o servidor lê em outra.
	private volatile IntUnaryOperator resposta;

	AvisadorFalso() throws IOException {
		voltarAoNormal();
		// Porta 0 = o sistema escolhe uma livre.
		servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		servidor.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
		servidor.createContext("/", conversa -> {
			try (conversa) {
				conversa.sendResponseHeaders(resposta.applyAsInt(chamadas.incrementAndGet()), -1); // -1 = sem corpo
			}
		});
		servidor.start();
	}

	String url() {
		return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/";
	}

	/** Aceita tudo com 204 e zera a contagem. */
	public final void voltarAoNormal() {
		resposta = chamada -> 204;
		chamadas.set(0);
	}

	/** Recebe o número da chamada e devolve o status. Exemplo: {@code responder(n -> n < 3 ? 504 : 204)}. */
	public void responder(IntUnaryOperator nova) {
		resposta = nova;
	}

	/** O Spring chama sozinho ao encerrar, por causa do nome. */
	public void close() {
		servidor.stop(0);
	}

}
