import { HttpClient } from '@angular/common/http';
import { computed, inject, Service, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Quem está logado. O login é o da carteira: as notificações não têm usuários.
 *
 * O token fica SÓ NA MEMÓRIA desta aba, num signal. Onde mais ele poderia ficar?
 *   localStorage     sobrevive ao F5, mas qualquer script que rode na página consegue ler. Basta uma biblioteca
 *                    invadida (ataque XSS) para o token de ADMIN ir embora
 *   cookie HttpOnly  o script não lê, e sobrevive ao F5. É o melhor, mas precisa de um servidor que o crie
 *                    (o padrão BFF, no projeto 9)
 *   memória          some ao recarregar, e a pessoa entra de novo. Para um painel interno, é um preço baixo
 */
@Service()
export class SessaoService {
  private readonly httpClient = inject(HttpClient);
  private readonly tokenAtual = signal<string | undefined>(undefined);

  readonly token = this.tokenAtual.asReadonly();
  readonly logado = computed(() => this.tokenAtual() !== undefined);

  /** Falha com HttpErrorResponse 401 se o e-mail ou a senha estiverem errados. */
  async entrar(credenciais: { email: string; senha: string }): Promise<void> {
    const resposta = await firstValueFrom(
      this.httpClient.post<{ token: string }>('/api/carteira/login', credenciais),
    );
    this.tokenAtual.set(resposta.token);
  }

  sair(): void {
    this.tokenAtual.set(undefined);
  }
}
