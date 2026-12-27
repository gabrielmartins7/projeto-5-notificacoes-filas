import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { mensagemDoErro } from '../erro-da-api';
import { FocoService } from '../foco-service';
import { MensagemService } from '../mensagem-service';
import { FalhaService } from './falha-service';

/** Uma falha: o que aconteceu, a mensagem como ela chegou e o botão de reprocessar. */
@Component({
  selector: 'app-detalhe-da-falha',
  imports: [DatePipe, RouterLink],
  template: `
    <h2 tabindex="-1">Falha {{ id() }}</h2>
    <p><a routerLink="/falhas">Voltar para a lista</a></p>

    @if (erroAoCarregar(); as erro) {
      <p role="alert" class="erro">{{ erro }}</p>
      <button type="button" (click)="recarregar()">Tentar de novo</button>
    } @else if (!detalhe.hasValue()) {
      <p role="status">Carregando...</p>
    } @else {
      @let falha = detalhe.value().falha;
      <!-- dl: lista de "nome: valor". O leitor de tela lê os pares juntos. -->
      <dl>
        <dt>Motivo</dt>
        <dd>{{ falha.motivo }}</dd>
        <dt>Quando</dt>
        <dd>{{ falha.falhouEm | date: 'dd/MM/yyyy HH:mm:ss' }}</dd>
        <dt>Tentativas</dt>
        <dd>{{ falha.rodadas }}</dd>
        <dt>Rastreio</dt>
        <dd>
          @if (falha.rastreioId) {
            <code>{{ falha.rastreioId }}</code> (procure por ele nos logs)
          } @else {
            sem rastreio
          }
        </dd>
      </dl>

      <h3>Mensagem</h3>
      <!-- {{ }} mostra como TEXTO. Se a mensagem tivesse um <script>, ele apareceria escrito, sem rodar. -->
      <pre>{{ detalhe.value().conteudo }}</pre>

      @if (falha.reprocessadaEm) {
        <p>
          Reprocessada em {{ falha.reprocessadaEm | date: 'dd/MM/yyyy HH:mm:ss' }}, pelo usuário
          {{ falha.reprocessadaPor }}. Se ela falhou de novo, está na lista como outra falha.
        </p>
      } @else {
        <button type="button" (click)="reprocessar(falha.id)" [attr.aria-disabled]="enviando()">
          {{ enviando() ? 'Reprocessando...' : 'Reprocessar' }}
        </button>
      }
      @if (erroAoReprocessar(); as erro) {
        <p role="alert" class="erro">{{ erro }}</p>
      }
    }
  `,
  styles: `
    dl {
      display: grid;
      grid-template-columns: max-content 1fr;
      gap: 0.25rem 1rem;
    }
    dt {
      font-weight: bold;
    }
    dd {
      margin: 0;
      overflow-wrap: anywhere;
    }
    pre {
      padding: 1rem;
      border: 1px solid var(--borda);
      border-radius: 0.375rem;
      /* Quebra as linhas compridas em vez de criar uma barra de rolagem. */
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
  `,
})
export class DetalheDaFalha {
  private readonly falhaService = inject(FalhaService);
  private readonly mensagemService = inject(MensagemService);
  private readonly focoService = inject(FocoService);
  private readonly router = inject(Router);

  /** Vem da rota falhas/:id. */
  readonly id = input.required<string>();

  protected readonly detalhe = this.falhaService.buscar(this.id);
  protected readonly enviando = signal(false);
  protected readonly erroAoReprocessar = signal<string | undefined>(undefined);

  protected readonly erroAoCarregar = computed(() => {
    const erro = this.detalhe.error();
    return erro ? mensagemDoErro(erro) : undefined;
  });

  /**
   * Sem "tem certeza?": reprocessar algo já avisado não avisa de novo, então um clique errado não faz mal. Guarde a
   * pergunta para o que não tem volta; feita sempre, ninguém mais lê.
   */
  protected async reprocessar(id: number): Promise<void> {
    if (this.enviando()) return; // clique duplo
    this.enviando.set(true);
    this.erroAoReprocessar.set(undefined);
    try {
      await this.falhaService.reprocessar(id);
      this.mensagemService.mostrar(
        `Falha ${id} devolvida à fila. Se ela falhar de novo, aparece aqui como outra falha.`,
      );
      await this.router.navigate(['/falhas']);
    } catch (erro) {
      this.erroAoReprocessar.set(mensagemDoErro(erro));
      // 409: outra pessoa chegou antes. Busca de novo, para mostrar quem foi e tirar o botão.
      if (erro instanceof HttpErrorResponse && erro.status === 409) this.recarregar();
    } finally {
      this.enviando.set(false);
    }
  }

  protected recarregar(): void {
    this.detalhe.reload();
    this.focoService.focarTitulo(); // o botão clicado some
  }
}
