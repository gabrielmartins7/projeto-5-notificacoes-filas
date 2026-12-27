import { HttpErrorResponse } from '@angular/common/http';

const SERVIDOR = 'Não foi possível falar com o servidor. Tente de novo em instantes.';

/**
 * O texto que a pessoa vê quando um pedido falha. Exemplos:
 *   403                                              -> 'Sua conta não tem permissão...'
 *   409 { "detail": "A falha 7 já foi reprocessada" } -> o próprio texto da API
 *   serviço desligado (sem "detail")                 -> 'Não foi possível falar com o servidor...'
 */
export function mensagemDoErro(erro: unknown): string {
  if (!(erro instanceof HttpErrorResponse)) return SERVIDOR;
  if (erro.status === 403) {
    return 'Sua conta não tem permissão para ver as falhas. É preciso ser administrador.';
  }
  return lerDetalhe(erro.error) ?? SERVIDOR;
}

/** Nossas APIs explicam o erro em "detail". "unknown", e não "any": obriga a conferir o formato antes de usar. */
function lerDetalhe(corpo: unknown): string | undefined {
  return typeof corpo === 'object' &&
    corpo !== null &&
    'detail' in corpo &&
    typeof corpo.detail === 'string'
    ? corpo.detail
    : undefined;
}
