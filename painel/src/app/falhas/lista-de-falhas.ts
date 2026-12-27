import { DatePipe } from '@angular/common';
import { Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { mensagemDoErro } from '../erro-da-api';
import { FOCAR_TITULO, FocoService } from '../foco-service';
import { Situacao } from './falha';
import { FalhaService } from './falha-service';

/**
 * A lista. O filtro mora na URL: F5, Voltar e um link enviado a um colega funcionam de graça.
 *   /falhas                                 pendentes, da mais nova para a mais velha
 *   /falhas?situacao=REPROCESSADA           o histórico
 *   /falhas?antesDe=57                      a continuação
 */
@Component({
  selector: 'app-lista-de-falhas',
  imports: [DatePipe, RouterLink],
  template: `
    <h2 tabindex="-1">
      {{ situacaoAtual() === 'PENDENTE' ? 'Falhas pendentes' : 'Falhas reprocessadas' }}
    </h2>

    <nav aria-label="Situação">
      <!-- aria-current: diz ao leitor de tela qual das duas está aberta. O sublinhado some só para quem enxerga. -->
      <a
        routerLink="/falhas"
        [state]="focarTitulo"
        [attr.aria-current]="situacaoAtual() === 'PENDENTE' ? 'page' : null"
        >Pendentes</a
      >
      <a
        routerLink="/falhas"
        [queryParams]="{ situacao: 'REPROCESSADA' }"
        [state]="focarTitulo"
        [attr.aria-current]="situacaoAtual() === 'REPROCESSADA' ? 'page' : null"
        >Reprocessadas</a
      >
      <button type="button" (click)="pagina.reload()">Atualizar</button>
    </nav>

    <p role="status">
      @if (pagina.isLoading()) {
        Carregando...
      } @else if (falhas()?.length === 0) {
        {{ situacaoAtual() === 'PENDENTE' ? 'Nenhuma falha pendente.' : 'Nenhuma falha aqui.' }}
      }
    </p>

    @if (erro(); as erro) {
      <p role="alert" class="erro">{{ erro }}</p>
      <button type="button" (click)="tentarDeNovo()">Tentar de novo</button>
    } @else if (falhas()?.length) {
      <!-- Tela estreita: a tabela rola aqui dentro, e a página não. tabindex: para rolar também pelo teclado. -->
      <div class="rolagem" role="region" aria-label="Tabela de falhas" tabindex="0">
        <table>
          <thead>
            <tr>
              <th scope="col">Falha</th>
              <th scope="col">Quando</th>
              <th scope="col">Motivo</th>
              <th scope="col">Tentativas</th>
              @if (situacaoAtual() === 'REPROCESSADA') {
                <th scope="col">Reprocessada</th>
              }
            </tr>
          </thead>
          <tbody>
            @for (falha of falhas(); track falha.id) {
              <tr>
                <!-- "Falha 7", e não "ver": o leitor de tela pode listar só os links, fora da tabela. -->
                <td>
                  <a [routerLink]="['/falhas', falha.id]">Falha {{ falha.id }}</a>
                </td>
                <td>{{ falha.falhouEm | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                <td class="motivo">{{ falha.motivo }}</td>
                <td>{{ falha.rodadas }}</td>
                @if (situacaoAtual() === 'REPROCESSADA') {
                  <td>
                    {{ falha.reprocessadaEm | date: 'dd/MM/yyyy HH:mm:ss' }}, pelo usuário
                    {{ falha.reprocessadaPor }}
                  </td>
                }
              </tr>
            }
          </tbody>
        </table>
      </div>
    }

    @if (antesDe() || proximo()) {
      <nav aria-label="Páginas">
        @if (antesDe()) {
          <a
            routerLink="/falhas"
            [queryParams]="{ antesDe: null }"
            [state]="focarTitulo"
            queryParamsHandling="merge"
            >Mais novas</a
          >
        }
        @if (proximo(); as proximo) {
          <a
            routerLink="/falhas"
            [queryParams]="{ antesDe: proximo }"
            [state]="focarTitulo"
            queryParamsHandling="merge"
            >Mais antigas</a
          >
        }
      </nav>
    }
  `,
  styles: `
    nav {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 1rem;
      margin-block: 0.5rem;
    }
    [aria-current] {
      font-weight: bold;
      text-decoration: none;
    }
    .rolagem {
      overflow-x: auto;
    }
    table {
      width: 100%;
      border-collapse: collapse;
    }
    th,
    td {
      padding: 0.5rem;
      border-bottom: 1px solid var(--borda);
      text-align: left;
      vertical-align: top;
    }
    td a {
      white-space: nowrap;
    }
    /* O motivo pode ter um endereço comprido, sem espaços: quebra em qualquer ponto. */
    .motivo {
      min-width: 16rem;
      overflow-wrap: anywhere;
    }
  `,
})
export class ListaDeFalhas {
  private readonly falhaService = inject(FalhaService);
  private readonly focoService = inject(FocoService);

  // Um input por parâmetro da URL. Quem os preenche é o roteador (withComponentInputBinding).
  readonly situacao = input<string>();
  readonly antesDe = input<string>();

  protected readonly focarTitulo = FOCAR_TITULO;

  /** O que está na URL qualquer um digita. Só dois valores valem; o resto vira o padrão. */
  protected readonly situacaoAtual = computed<Situacao>(() =>
    this.situacao() === 'REPROCESSADA' ? 'REPROCESSADA' : 'PENDENTE',
  );

  protected readonly pagina = this.falhaService.listar(() => ({
    situacao: this.situacaoAtual(),
    antesDe: this.antesDe(),
  }));

  // hasValue() antes de value(): com erro, ler value() lança exceção.
  protected readonly falhas = computed(() =>
    this.pagina.hasValue() ? this.pagina.value().falhas : undefined,
  );
  protected readonly proximo = computed(() =>
    this.pagina.hasValue() ? this.pagina.value().proximo : null,
  );
  protected readonly erro = computed(() => {
    const erro = this.pagina.error();
    return erro ? mensagemDoErro(erro) : undefined;
  });

  /** O botão some assim que a busca recomeça; o foco vai para o título em vez de se perder. */
  protected tentarDeNovo(): void {
    this.pagina.reload();
    this.focoService.focarTitulo();
  }
}
