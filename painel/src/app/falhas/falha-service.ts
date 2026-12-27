import { HttpClient, httpResource, HttpResourceRef } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { FalhaDetalhe, PaginaDeFalhas, Situacao } from './falha';

const FALHAS = '/api/notificacoes/falhas';

/** Conversa com a API de notificações. Quem põe o token é o sessaoInterceptor. */
@Service()
export class FalhaService {
  private readonly httpClient = inject(HttpClient);

  /**
   * Recebe uma FUNÇÃO, e não o filtro pronto: o httpResource anota quais signals ela leu e, quando algum muda, busca de
   * novo sozinho, cancelando o pedido anterior.
   */
  listar(
    filtro: () => { situacao: Situacao; antesDe: string | undefined },
  ): HttpResourceRef<PaginaDeFalhas | undefined> {
    return httpResource<PaginaDeFalhas>(() => {
      const { situacao, antesDe } = filtro();
      const params: Record<string, string> = antesDe ? { situacao, antesDe } : { situacao };
      return { url: FALHAS, params };
    });
  }

  buscar(id: () => string): HttpResourceRef<FalhaDetalhe | undefined> {
    return httpResource<FalhaDetalhe>(() => `${FALHAS}/${encodeURIComponent(id())}`);
  }

  /** HttpClient, e não httpResource: o resource pode refazer o pedido sozinho, e isso é perigoso em algo que muda dados. */
  async reprocessar(id: number): Promise<void> {
    await firstValueFrom(this.httpClient.post(`${FALHAS}/${id}/reprocessar`, null));
  }
}
