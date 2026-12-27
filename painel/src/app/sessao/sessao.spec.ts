import { HttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { FALHA, FALHAS, LOGIN, PainelDeTeste } from '../../apoio-de-teste';

/** Entrar, sair, sessão vencida, e para onde o token vai (e não vai). */
describe('sessão', () => {
  let painel: PainelDeTeste;
  const VAZIA = { falhas: [], proximo: null };

  afterEach(() => painel.desmontar());

  it('sem login, vai para a tela de entrar e não pede nada à API', async () => {
    painel = await PainelDeTeste.montar('/falhas');

    expect(painel.router.url).toBe('/entrar?voltar=%2Ffalhas');
    painel.http.expectNone(FALHAS);
  });

  it('depois de entrar, abre o endereço que a pessoa queria', async () => {
    painel = await PainelDeTeste.montar('/falhas/7');
    await painel.entrar();

    expect(painel.router.url).toBe('/falhas/7');
    await painel.responder(`${FALHAS}/7`, { falha: FALHA, conteudo: '{}' });
  });

  it('um "voltar" apontando para outro site não tira a pessoa do painel', async () => {
    painel = await PainelDeTeste.montar('/entrar?voltar=https:%2F%2Foutro-site.example');
    await painel.entrar();

    // Endereço desconhecido: a rota '**' leva para a lista.
    expect(painel.router.url).toBe('/falhas');
    await painel.responder(FALHAS, VAZIA);
  });

  it('senha errada: explica e continua na tela', async () => {
    painel = await PainelDeTeste.montar();
    painel.digitar('#email', 'ana@exemplo.com');
    painel.digitar('#senha', 'errada');
    await painel.clicar('Entrar');
    await painel.responder(LOGIN, { detail: 'E-mail ou senha incorretos' }, 401);

    expect(painel.um('[role=alert]').textContent).toBe('E-mail ou senha incorretos.');
    expect(painel.texto).not.toContain('sessão venceu');
  });

  it('campos vazios: não chama a API e leva o foco ao primeiro erro', async () => {
    painel = await PainelDeTeste.montar();
    await painel.clicar('Entrar');

    painel.http.expectNone(LOGIN);
    expect(painel.texto).toContain('informe o e-mail');
    expect(document.activeElement?.id).toBe('email');
  });

  it('o token vai para as notificações, e para mais ninguém', async () => {
    painel = await PainelDeTeste.montar();
    await painel.entrar();

    const lista = painel.http.expectOne((p) => p.url === FALHAS);
    expect(lista.request.headers.get('Authorization')).toBe('Bearer token-de-teste');
    lista.flush(VAZIA);

    for (const url of ['https://outro-site.example/dados', '/api/carteira/login']) {
      TestBed.inject(HttpClient).get(url).subscribe();
      const outro = painel.http.expectOne(url);
      expect(outro.request.headers.has('Authorization')).toBe(false);
      outro.flush({});
    }
  });

  it('sessão vencida: avisa, pede login e volta para o mesmo lugar', async () => {
    painel = await PainelDeTeste.montar('/falhas/7');
    await painel.entrar();
    await painel.responder(`${FALHAS}/7`, null, 401);

    expect(painel.router.url).toBe('/entrar?voltar=%2Ffalhas%2F7');
    expect(painel.texto).toContain('Sua sessão venceu');

    await painel.entrar();
    expect(painel.router.url).toBe('/falhas/7');
    await painel.responder(`${FALHAS}/7`, { falha: FALHA, conteudo: '{}' });
  });

  it('sair esquece o token: a lista volta a exigir login', async () => {
    painel = await PainelDeTeste.montar();
    await painel.entrar();
    await painel.responder(FALHAS, VAZIA);
    await painel.clicar('Sair');
    await painel.irPara('/falhas');

    expect(painel.router.url).toBe('/entrar?voltar=%2Ffalhas');
    expect(painel.acao('Sair')).toBeUndefined();
  });
});
