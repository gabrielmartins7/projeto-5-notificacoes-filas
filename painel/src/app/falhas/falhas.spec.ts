import { FALHA, FALHAS, PainelDeTeste } from '../../apoio-de-teste';

/** Ver as falhas e reprocessar. */
describe('falhas', () => {
  let painel: PainelDeTeste;
  const UMA = { falhas: [FALHA], proximo: null };
  const DETALHE = { falha: FALHA, conteudo: '{ "transferenciaId": 42 }' };

  const parametros = () => {
    const pedido = painel.http.expectOne((p) => p.url === FALHAS);
    pedido.flush({ falhas: [FALHA], proximo: 7 });
    return pedido.request.params.toString();
  };

  beforeEach(async () => {
    painel = await PainelDeTeste.montar();
    await painel.entrar();
  });
  afterEach(() => painel.desmontar());

  it('lista as pendentes, com data e motivo', async () => {
    await painel.responder(FALHAS, UMA);

    const linha = painel.um('tbody tr').textContent;
    expect(linha).toContain('Falha 7');
    expect(linha).toContain('27/12/2026');
    expect(linha).toContain('o serviço de avisos não respondeu');
  });

  it('sem falhas, diz isso em vez de mostrar uma tabela vazia', async () => {
    await painel.responder(FALHAS, { falhas: [], proximo: null });

    expect(painel.texto).toContain('Nenhuma falha pendente.');
    expect(painel.tela.querySelector('table')).toBeNull();
  });

  it('filtro e página ficam na URL e chegam à API', async () => {
    expect(parametros()).toBe('situacao=PENDENTE');
    await painel.assentar();

    await painel.clicar('Reprocessadas');
    expect(parametros()).toBe('situacao=REPROCESSADA');
    await painel.assentar();

    await painel.clicar('Mais antigas');
    expect(painel.router.url).toBe('/falhas?situacao=REPROCESSADA&antesDe=7');
    expect(parametros()).toBe('situacao=REPROCESSADA&antesDe=7');
    await painel.assentar();

    // Trocar de filtro recomeça do topo: o "antes de 7" era da outra lista.
    await painel.clicar('Pendentes');
    expect(painel.router.url).toBe('/falhas');
    expect(parametros()).toBe('situacao=PENDENTE');
  });

  it('situação inventada na URL vira pendentes', async () => {
    await painel.responder(FALHAS, UMA);
    await painel.irPara('/falhas?situacao=QUALQUER');

    // Continua PENDENTE: nada mudou para a API, então nem há pedido novo (o verify do fim confere).
    expect(painel.um('h2').textContent).toContain('Falhas pendentes');
  });

  it('quem não é administrador recebe uma explicação', async () => {
    await painel.responder(FALHAS, null, 403);

    expect(painel.um('[role=alert]').textContent).toContain('É preciso ser administrador');
  });

  it('servidor fora do ar: avisa, e "Tentar de novo" funciona', async () => {
    await painel.responder(FALHAS, null, 504);
    expect(painel.um('[role=alert]').textContent).toContain(
      'Não foi possível falar com o servidor',
    );

    await painel.clicar('Tentar de novo');
    await painel.responder(FALHAS, UMA);
    expect(painel.texto).toContain('Falha 7');
  });

  describe('no detalhe', () => {
    beforeEach(async () => {
      await painel.responder(FALHAS, UMA);
      await painel.clicar('Falha 7');
    });

    it('mostra o rastreio e a mensagem como texto, mesmo que ela tenha HTML', async () => {
      const perigosa = '<img src=x onerror="alert(1)">';
      await painel.responder(`${FALHAS}/7`, { falha: FALHA, conteudo: perigosa });

      expect(painel.texto).toContain('pedido-de-teste');
      expect(painel.um('pre').textContent).toBe(perigosa);
      expect(painel.tela.querySelector('pre img')).toBeNull();
    });

    it('reprocessar volta para a lista e confirma', async () => {
      await painel.responder(`${FALHAS}/7`, DETALHE);
      await painel.clicar('Reprocessar');
      await painel.responder(`${FALHAS}/7/reprocessar`, null, 202);

      expect(painel.router.url).toBe('/falhas');
      expect(painel.um('.aviso').textContent).toContain('Falha 7 devolvida à fila');
      await painel.responder(FALHAS, { falhas: [], proximo: null });
    });

    it('clique duplo manda um pedido só', async () => {
      await painel.responder(`${FALHAS}/7`, DETALHE);
      await painel.clicar('Reprocessar');
      await painel.clicar('Reprocessando...');

      // responder() falha se houver mais de um pedido.
      await painel.responder(`${FALHAS}/7/reprocessar`, null, 202);
      await painel.responder(FALHAS, UMA);
    });

    it('409: outra pessoa chegou antes; mostra quem foi e tira o botão', async () => {
      await painel.responder(`${FALHAS}/7`, DETALHE);
      await painel.clicar('Reprocessar');
      const detail = 'A falha 7 já foi reprocessada';
      await painel.responder(`${FALHAS}/7/reprocessar`, { detail }, 409);
      const feita = { ...FALHA, reprocessadaEm: '2026-12-27T16:00:00Z', reprocessadaPor: 3 };
      await painel.responder(`${FALHAS}/7`, { ...DETALHE, falha: feita });

      expect(painel.um('[role=alert]').textContent).toBe(detail);
      expect(painel.texto).toContain('pelo usuário 3');
      expect(painel.acao('Reprocessar')).toBeUndefined();
    });

    it('503: a fila não respondeu; continua na tela e deixa tentar de novo', async () => {
      await painel.responder(`${FALHAS}/7`, DETALHE);
      await painel.clicar('Reprocessar');
      await painel.responder(`${FALHAS}/7/reprocessar`, { detail: 'Fila fora do ar' }, 503);

      expect(painel.um('[role=alert]').textContent).toBe('Fila fora do ar');
      expect(painel.router.url).toBe('/falhas/7');
      expect(painel.acao('Reprocessar')).toBeDefined();
    });

    it('404: falha que não existe', async () => {
      await painel.responder(`${FALHAS}/7`, { detail: 'Falha 7 não encontrada' }, 404);

      expect(painel.um('[role=alert]').textContent).toBe('Falha 7 não encontrada');
    });
  });
});
