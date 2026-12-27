package io.github.gabrielmartins7.notificacoes.falha;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Exceções viram respostas no formato Problem Details, como na carteira. O service não sabe que existe HTTP. */
@RestControllerAdvice
class FalhaErroHandler {

	@ExceptionHandler
	ProblemDetail naoEncontrada(FalhaNaoEncontradaException erro) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, erro.getMessage());
	}

	/** 409: o pedido está certo, mas não combina com a situação atual. Alguém chegou antes. */
	@ExceptionHandler
	ProblemDetail jaReprocessada(FalhaJaReprocessadaException erro) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, erro.getMessage());
	}

	@ExceptionHandler
	ProblemDetail filaFora(FilaForaException erro) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, erro.getMessage());
	}

}
