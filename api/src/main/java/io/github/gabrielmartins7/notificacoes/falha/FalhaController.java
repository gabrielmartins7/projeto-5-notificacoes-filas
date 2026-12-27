package io.github.gabrielmartins7.notificacoes.falha;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Só para o administrador. Quem confere isso é a {@code SegurancaConfig}, antes de chegar aqui. */
@RestController
@RequestMapping("/falhas")
class FalhaController {

	private final FalhaService falhaService;

	FalhaController(FalhaService falhaService) {
		this.falhaService = falhaService;
	}

	/** Exemplo: {@code /falhas?tamanho=2}. Para continuar, repita com o {@code proximo}: {@code ?tamanho=2&antesDe=57}. */
	@GetMapping
	PaginaDeFalhasDTO listar(@RequestParam(defaultValue = "PENDENTE") SituacaoEnum situacao,
			@RequestParam(defaultValue = "" + Long.MAX_VALUE) long antesDe,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int tamanho) {
		return falhaService.listar(situacao, antesDe, tamanho);
	}

	@GetMapping("/{id}")
	FalhaDetalheDTO buscar(@PathVariable long id) {
		return falhaService.buscar(id);
	}

	/**
	 * 202 Accepted, e não 200: "aceitei, e vou fazer". A mensagem só voltou para a fila, e ainda pode falhar de novo.
	 *
	 * <p>POST, e não GET: isto muda algo. Navegadores e robôs seguem links GET por conta própria.
	 *
	 * @param autenticacao quem está logado; {@code getName()} é o id que veio no token
	 */
	@PostMapping("/{id}/reprocessar")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void reprocessar(@PathVariable long id, Authentication autenticacao) {
		falhaService.reprocessar(id, Long.parseLong(autenticacao.getName()));
	}

}
