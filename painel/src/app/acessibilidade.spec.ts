import axe from 'axe-core';
import { FALHA, FALHAS, LOGIN, PainelDeTeste } from '../apoio-de-teste';

/**
 * Acessibilidade da página inteira, em cada situação que a pessoa encontra. O axe acha o que dá para ver no HTML:
 * campo sem rótulo, aria-* errado, tabela sem cabeçalho. Ele não sabe se dá para usar só com o teclado; por isso há
 * também testes de foco.
 *
 * O contraste das cores fica de fora: o jsdom não desenha a página.
 */
describe('acessibilidade', () => {
  let painel: PainelDeTeste;
  const LISTA = { falhas: [FALHA], proximo: 7 };

  const conferir = async () => {
    const { violations } = await axe.run(document, {
      rules: { 'color-contrast': { enabled: false } },
    });
    expect(violations.map((v) => `${v.id}: ${v.nodes[0].html} -> ${v.help}`)).toEqual([]);
  };
  const focado = () => document.activeElement?.textContent.trim();

  beforeEach(async () => {
    document.documentElement.lang = 'pt-BR';
    painel = await PainelDeTeste.montar();
  });
  afterEach(() => painel.desmontar());

  it('entrar: tela limpa, campos vazios e senha errada', async () => {
    await conferir();

    await painel.clicar('Entrar');
    await conferir();

    painel.digitar('#email', 'ana@exemplo.com');
    painel.digitar('#senha', 'errada');
    await painel.clicar('Entrar');
    await painel.responder(LOGIN, null, 401);
    await conferir();
  });

  it('lista: pendentes, reprocessadas, vazia e com erro', async () => {
    await painel.entrar();
    await painel.responder(FALHAS, LISTA);
    await conferir();

    await painel.clicar('Reprocessadas');
    await painel.responder(FALHAS, LISTA);
    await conferir();

    await painel.clicar('Atualizar');
    await painel.responder(FALHAS, { falhas: [], proximo: null });
    await conferir();

    await painel.clicar('Atualizar');
    await painel.responder(FALHAS, null, 504);
    await conferir();
  });

  it('detalhe: carregado e com erro ao reprocessar', async () => {
    await painel.entrar();
    await painel.responder(FALHAS, LISTA);
    await painel.clicar('Falha 7');
    await painel.responder(`${FALHAS}/7`, { falha: FALHA, conteudo: '{}' });
    await conferir();

    await painel.clicar('Reprocessar');
    await painel.responder(`${FALHAS}/7/reprocessar`, null, 503);
    await conferir();
  });

  it('o foco vai para o título quando a tela muda', async () => {
    await painel.entrar();
    expect(focado()).toBe('Falhas pendentes');
    await painel.responder(FALHAS, LISTA);

    await painel.clicar('Falha 7');
    expect(focado()).toBe('Falha 7');
    await painel.responder(`${FALHAS}/7`, { falha: FALHA, conteudo: '{}' });

    await painel.clicar('Reprocessar');
    await painel.responder(`${FALHAS}/7/reprocessar`, null, 202);
    expect(focado()).toBe('Falhas pendentes');
    await painel.responder(FALHAS, LISTA);

    // "Mais antigas" é a mesma tela com outro conteúdo.
    await painel.clicar('Mais antigas');
    expect(focado()).toBe('Falhas pendentes');
    await painel.responder(FALHAS, LISTA);
  });
});
