import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router, withComponentInputBinding } from '@angular/router';
import { App } from './app/app';
import { routes } from './app/app.routes';
import { FalhaResumo } from './app/falhas/falha';
import { sessaoInterceptor } from './app/sessao/sessao-interceptor';

export const LOGIN = '/api/carteira/login';
export const FALHAS = '/api/notificacoes/falhas';

export const FALHA: FalhaResumo = {
  id: 7,
  motivo: 'ResourceAccessException: o serviço de avisos não respondeu',
  rodadas: 4,
  falhouEm: '2026-12-27T15:30:00Z',
  rastreioId: 'pedido-de-teste',
  reprocessadaEm: null,
  reprocessadaPor: null,
};

/**
 * O painel INTEIRO montado para teste: rotas, guard, interceptor e telas de verdade. Só o servidor é de mentira.
 * O teste age como uma pessoa. Exemplo:
 *   const painel = await PainelDeTeste.montar();
 *   await painel.entrar();                                               // digita, clica e responde o login
 *   await painel.responder(FALHAS, { falhas: [FALHA], proximo: null });  // o servidor devolve a lista
 *   await painel.clicar('Falha 7');
 */
export class PainelDeTeste {
  readonly http = TestBed.inject(HttpTestingController);
  readonly router = TestBed.inject(Router);

  private constructor(private readonly fixture: ComponentFixture<App>) {}

  static async montar(endereco = '/falhas'): Promise<PainelDeTeste> {
    TestBed.configureTestingModule({
      providers: [
        { provide: LOCALE_ID, useValue: 'pt-BR' },
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(withInterceptors([sessaoInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    const fixture = TestBed.createComponent(App);
    // O foco só funciona em elementos que estão no documento.
    document.body.appendChild(fixture.nativeElement);
    const painel = new PainelDeTeste(fixture);
    await painel.irPara(endereco);
    return painel;
  }

  get tela(): HTMLElement {
    return this.fixture.nativeElement as HTMLElement;
  }

  get texto(): string {
    return this.tela.textContent.replace(/\s+/g, ' ');
  }

  um<T extends HTMLElement>(seletor: string): T {
    const achado = this.tela.querySelector<T>(seletor);
    if (!achado) throw new Error(`não achei "${seletor}" em: ${this.texto}`);
    return achado;
  }

  /** Um link ou botão pelo texto exato, como a pessoa o enxerga. */
  acao(texto: string): HTMLElement | undefined {
    return [...this.tela.querySelectorAll<HTMLElement>('a, button')].find(
      (elemento) => elemento.textContent.trim() === texto,
    );
  }

  async clicar(texto: string): Promise<void> {
    const alvo = this.acao(texto);
    if (!alvo) throw new Error(`não achei "${texto}" em: ${this.texto}`);
    alvo.focus();
    alvo.click();
    await this.assentar();
  }

  digitar(seletor: string, valor: string): void {
    const campo = this.um<HTMLInputElement>(seletor);
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
  }

  async irPara(endereco: string): Promise<void> {
    await this.router.navigateByUrl(endereco);
    await this.assentar();
  }

  async entrar(): Promise<void> {
    this.digitar('#email', 'ana@exemplo.com');
    this.digitar('#senha', 'uma-senha-boa');
    await this.clicar('Entrar');
    await this.responder(LOGIN, { token: 'token-de-teste' });
  }

  /** Responde ao pedido que está esperando. Falha se não houver exatamente um para este endereço. */
  async responder(url: string, corpo: object | null, status = 200): Promise<void> {
    this.http
      .expectOne((pedido) => pedido.url === url)
      .flush(corpo, { status, statusText: String(status) });
    await this.assentar();
  }

  /** Dá tempo para navegação, promessas e desenho da tela terminarem. */
  async assentar(): Promise<void> {
    // Conta 4 voltas PARADAS. Enquanto houver navegação em curso, recomeça: na primeira visita a uma tela, o arquivo
    // dela ainda vai ser carregado, e o tempo disso varia de máquina para máquina.
    for (let voltas = 0; voltas < 4; voltas++) {
      await new Promise((pronto) => setTimeout(pronto));
      this.fixture.detectChanges();
      if (this.router.currentNavigation()) voltas = -1;
    }
  }

  desmontar(): void {
    this.http.verify(); // nenhum pedido a mais do que o teste esperava
    this.tela.remove();
  }
}
