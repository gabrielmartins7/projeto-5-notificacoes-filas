import { Component, inject } from '@angular/core';
import { Router, RouterOutlet } from '@angular/router';
import { FocoService } from './foco-service';
import { MensagemService } from './mensagem-service';
import { SessaoService } from './sessao/sessao-service';

/** Componente raiz: a moldura da aplicação. */
@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  template: `
    <header>
      <h1>Falhas de notificação</h1>
      @if (sessaoService.logado()) {
        <button type="button" (click)="sair()">Sair</button>
      }
    </header>
    <main>
      <!-- Sempre presente, mesmo vazio: o leitor de tela só anuncia mudanças numa área que já existia. -->
      <p role="status" class="aviso">{{ mensagemService.atual() }}</p>
      <router-outlet />
    </main>
  `,
  styles: `
    header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
    }
  `,
})
export class App {
  protected readonly sessaoService = inject(SessaoService);
  protected readonly mensagemService = inject(MensagemService);
  private readonly router = inject(Router);

  constructor() {
    inject(FocoService); // só injetar já basta: ele nasce aqui e passa a escutar as navegações
  }

  protected sair(): void {
    this.sessaoService.sair();
    this.mensagemService.limpar();
    void this.router.navigate(['/entrar']);
  }
}
