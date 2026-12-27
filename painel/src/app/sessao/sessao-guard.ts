import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { SessaoService } from './sessao-service';

/**
 * Sem login, vai para /entrar, levando o endereço que a pessoa queria. Exemplo: um colega manda o link /falhas/7;
 * você entra e cai direto na falha 7.
 *
 * Isto é CONFORTO, e não segurança: quem abre as ferramentas do navegador contorna. Quem protege os dados é o servidor,
 * que confere o token em cada pedido.
 */
export const sessaoGuard: CanActivateFn = (_rota, destino) =>
  inject(SessaoService).logado() ||
  inject(Router).createUrlTree(['/entrar'], { queryParams: { voltar: destino.url } });
