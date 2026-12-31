package io.github.gabrielmartins7.notificacoes.aparelho;

import jakarta.validation.constraints.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * O app conta em qual celular a pessoa está.
 * <pre>
 * PUT    /aparelhos/cXyz...   entrou: "este celular agora é meu"     204
 * DELETE /aparelhos/cXyz...   saiu: "não me avise mais aqui"         204, mesmo que já não esteja lá
 * </pre>
 * PUT, e não POST, porque repetir dá no mesmo: o app manda toda vez que abre.
 *
 * <p>De quem é o celular vem do TOKEN, e nunca do pedido. Um {@code ?usuarioId=1} deixaria qualquer um receber os avisos
 * da pessoa 1.
 */
@RestController
@RequestMapping("/aparelhos/{fid}")
class AparelhoController {

	/** O formato de um FID: 22 letras, números, "-" ou "_". Texto qualquer nem chega ao banco. */
	private static final String FORMATO = "[A-Za-z0-9_-]{22}";

	private final AparelhoService aparelhoService;

	AparelhoController(AparelhoService aparelhoService) {
		this.aparelhoService = aparelhoService;
	}

	@PutMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void registrar(@PathVariable @Pattern(regexp = FORMATO) String fid, @AuthenticationPrincipal Jwt token) {
		aparelhoService.registrar(fid, usuarioId(token));
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void sair(@PathVariable @Pattern(regexp = FORMATO) String fid, @AuthenticationPrincipal Jwt token) {
		aparelhoService.sair(fid, usuarioId(token));
	}

	private static long usuarioId(Jwt token) {
		return Long.parseLong(token.getSubject()); // o "sub" do token da carteira é o id da pessoa
	}

}
