package io.github.gabrielmartins7.notificacoes.seguranca;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/**
 * A carteira de mentira: publica uma chave e cria tokens iguais aos dela. Assim o teste passa pelo caminho inteiro (baixar
 * a chave, conferir a assinatura, ler o papel), e não só pela regra final.
 */
public class CarteiraFalsa {

	private final RSAKey chave = novaChave();

	private final HttpServer servidor;

	CarteiraFalsa() throws IOException {
		byte[] chaves = new JWKSet(chave.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
		servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		servidor.createContext("/.well-known/jwks.json", conversa -> {
			try (conversa) {
				conversa.getResponseHeaders().add("Content-Type", "application/json");
				conversa.sendResponseHeaders(200, chaves.length);
				conversa.getResponseBody().write(chaves);
			}
		});
		servidor.start();
	}

	String url() {
		return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/.well-known/jwks.json";
	}

	/** Exemplo: {@code token("7", "ADMIN")}. Papel nulo = um token de antes de o papel existir. */
	public String token(String usuarioId, String papel) {
		return assinar(chave, "carteira-digital", usuarioId, papel, Instant.now().plusSeconds(60));
	}

	public String vencido() {
		return assinar(chave, "carteira-digital", "7", "ADMIN", Instant.now().minusSeconds(120));
	}

	public String deOutroEmissor() {
		return assinar(chave, "outro-sistema", "7", "ADMIN", Instant.now().plusSeconds(60));
	}

	/** Diz que usou a chave da carteira (o mesmo kid), mas foi assinado com outra. */
	public String falsificado() {
		RSAKey outra = new RSAKey.Builder(novaChave()).keyID(chave.getKeyID()).build();
		return assinar(outra, "carteira-digital", "7", "ADMIN", Instant.now().plusSeconds(60));
	}

	private static String assinar(RSAKey chave, String emissor, String usuarioId, String papel, Instant vence) {
		try {
			SignedJWT token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(chave.getKeyID()).build(),
					new JWTClaimsSet.Builder().issuer(emissor)
						.subject(usuarioId)
						.claim("papel", papel)
						.expirationTime(Date.from(vence))
						.build());
			token.sign(new RSASSASigner(chave));
			return token.serialize();
		}
		catch (JOSEException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static RSAKey novaChave() {
		try {
			return new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
		}
		catch (JOSEException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** O Spring chama sozinho ao encerrar, por causa do nome. */
	public void close() {
		servidor.stop(0);
	}

}
