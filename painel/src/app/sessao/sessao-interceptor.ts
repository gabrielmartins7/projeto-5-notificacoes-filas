import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { tap } from 'rxjs';
import { MensagemService } from '../mensagem-service';
import { SessaoService } from './sessao-service';

/**
 * Passa por todo pedido HTTP. Põe o token nos que vão para as notificações e percebe quando ele venceu (30 minutos).
 *
 * Só para elas: mandar o token a qualquer endereço seria entregá-lo a outro sistema sem querer. O login também fica de
 * fora, porque lá o 401 quer dizer "senha errada", e não "sessão vencida".
 */
export const sessaoInterceptor: HttpInterceptorFn = (pedido, proximo) => {
  if (!pedido.url.startsWith('/api/notificacoes/')) return proximo(pedido);

  const sessaoService = inject(SessaoService);
  const mensagemService = inject(MensagemService);
  const router = inject(Router);

  const token = sessaoService.token();
  // O pedido não pode ser alterado; clone() faz uma cópia com o header a mais.
  const comToken = token
    ? pedido.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
    : pedido;

  return proximo(comToken).pipe(
    tap({
      error: (erro: unknown) => {
        const recusado = erro instanceof HttpErrorResponse && erro.status === 401;
        // logado(): se dois pedidos vencerem juntos, só o primeiro leva para o login.
        if (recusado && sessaoService.logado()) {
          sessaoService.sair();
          mensagemService.mostrar('Sua sessão venceu. Entre de novo para continuar.');
          void router.navigate(['/entrar'], { queryParams: { voltar: router.url } });
        }
      },
    }),
  );
};
