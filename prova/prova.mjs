// =====================================================================================================================
// PROVA FINAL: derruba tudo de propósito, enquanto gente paga, e no fim confere se cada pagamento virou aviso.
//
//   node prova/prova.mjs quedas rabbitmq      cinco quedas durante os pagamentos, com os eventos pelo RabbitMQ
//   node prova/prova.mjs quedas kafka         as mesmas, pelo Kafka
//   node prova/prova.mjs vazao rabbitmq       600 avisos acumulados e 10 consumidores: em quanto tempo a fila esvazia?
//   node prova/prova.mjs vazao kafka
//
// O que ele liga, e desliga no final:
//   4 containers        RabbitMQ, Kafka e dois PostgreSQL (prova/compose.yaml), em portas que não são as suas
//   carteira            o programa de verdade, do projeto 4, na 8093
//   notificações        o programa de verdade, deste projeto, na 8094
//   serviços externos   FALSOS, dentro deste script. Nunca mandamos carga ao util.devi.tools, que é de outra pessoa
//
// Precisa do JDK 25 no JAVA_HOME, do Node 24, do Docker ligado e do projeto 4 na pasta ao lado (ou em CARTEIRA=caminho).
// =====================================================================================================================

import { execFile, spawn, spawnSync } from 'node:child_process';
import { generateKeyPairSync, randomUUID } from 'node:crypto';
import { existsSync, mkdirSync, openSync, readFileSync } from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { setTimeout as esperar } from 'node:timers/promises';
import { promisify } from 'node:util';

const [modo, broker] = process.argv.slice(2);
if (!['quedas', 'vazao'].includes(modo) || !['rabbitmq', 'kafka'].includes(broker)) {
  console.error('Uso: node prova/prova.mjs <quedas|vazao> <rabbitmq|kafka>');
  process.exit(2);
}

const AQUI = import.meta.dirname;
const API = path.join(AQUI, '..', 'api');
const CARTEIRA = path.resolve(process.env.CARTEIRA ?? path.join(AQUI, '..', '..', 'projeto-4-carteira-digital'));
const SAIDA = path.join(AQUI, 'saida'); // os logs dos dois serviços
const URL_CARTEIRA = 'http://localhost:8093';
const URL_NOTIFICACOES = 'http://localhost:8094';
const PORTA_FALSOS = 9096;
const WINDOWS = process.platform === 'win32';
const PESSOAS = 20;
const DEPOSITO = 10_000; // em reais. Sobra: ninguém fica sem saldo, e todo pedido termina em 201
const CONSUMIDORES = modo === 'vazao' ? 10 : 4;

const inicio = Date.now();
const relogio = () => `${((Date.now() - inicio) / 1000).toFixed(0).padStart(4)} s`;
const dizer = (texto) => console.log(`${relogio()}  ${texto}`);

// ------------------------------------------------------------------------------------- os serviços externos, de mentira

const avisador = {
  fora: false,                               // true = responde 504, como o de verdade nos dias ruins
  demora: modo === 'vazao' ? 300 : 100,      // milissegundos
  feitos: 0,                                 // quantos avisos saíram de verdade (204)
  primeiro: 0, ultimo: 0,                    // a hora do primeiro e do último
};

const falsos = http.createServer(async (pedido, resposta) => {
  pedido.resume();
  if (pedido.method === 'GET') { // o autorizador: sempre "sim"
    resposta.setHeader('content-type', 'application/json');
    resposta.end('{"status":"success","data":{"authorization":true}}');
    return;
  }
  await esperar(avisador.demora);
  if (!avisador.fora) {
    avisador.feitos++;
    avisador.primeiro ||= Date.now();
    avisador.ultimo = Date.now();
  }
  resposta.statusCode = avisador.fora ? 504 : 204;
  resposta.end();
});

// --------------------------------------------------------------------------------------------------- ligar e derrubar

const executar = promisify(execFile);

/** Sem travar o script: um comando "Sync" pararia também os pagamentos, justo durante a queda que queremos medir. */
async function compose(...comando) {
  const { stdout } = await executar('docker', ['compose', '-f', path.join(AQUI, 'compose.yaml'), ...comando],
    { maxBuffer: 50_000_000 });
  return stdout;
}

/** Um número, ou uma lista deles, vindo direto do banco: a prova não confia no que os serviços dizem de si. */
async function consultar(banco, sql) {
  const linhas = await compose('exec', '-T', `banco-${banco}`, 'psql', '-U', 'prova', '-d', banco, '-Atc', sql);
  return linhas.split('\n').filter(Boolean).map(Number);
}

function empacotar(nome, pasta) {
  // Pelo shell, porque o Windows não abre um .cmd de outro jeito. O texto é fixo: nada de fora entra nele.
  const { status } = spawnSync(`${WINDOWS ? '.\\mvnw.cmd' : './mvnw'} -q -DskipTests package`,
    { cwd: pasta, shell: true, stdio: 'inherit' });
  if (status !== 0) throw new Error(`Não consegui empacotar ${nome}, em ${pasta}`);
}

// A chave que assina os tokens. Sem uma fixa, a carteira sortearia outra ao religar, e todos os logins deixariam de valer.
const chavePrivada = generateKeyPairSync('rsa', { modulusLength: 2048 }).privateKey
  .export({ type: 'pkcs8', format: 'der' }).toString('base64');

const servicos = {
  carteira: {
    jar: path.join(CARTEIRA, 'target', 'carteira-0.0.1-SNAPSHOT.jar'), url: URL_CARTEIRA,
    ajustes: ['--server.port=8093', '--spring.datasource.url=jdbc:postgresql://localhost:5465/carteira',
      `--carteira.outbox.broker=${broker}`, `--carteira.autorizador.url=http://localhost:${PORTA_FALSOS}/`,
      // Todos se cadastram do mesmo endereço, e o limite normal, de 10, barraria a metade.
      '--carteira.tentativas.cadastros-por-endereco=1000'],
  },
  notificacoes: {
    jar: path.join(API, 'target', 'notificacoes-0.0.1-SNAPSHOT.jar'), url: URL_NOTIFICACOES,
    ajustes: ['--server.port=8094', '--spring.datasource.url=jdbc:postgresql://localhost:5466/notificacoes',
      `--notificacoes.aviso.url=http://localhost:${PORTA_FALSOS}/`,
      `--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${URL_CARTEIRA}/.well-known/jwks.json`,
      // As esperas de verdade, de até 30 minutos, tornariam a prova longa demais.
      '--notificacoes.fila.esperas=5s,15s,30s',
      '--notificacoes.vigia.intervalo=2s', '--notificacoes.vigia.limite=50',
      `--spring.rabbitmq.listener.simple.concurrency=${CONSUMIDORES}`,
      // No Kafka, o normal são 3, uma por partição. Na vazão pedimos 10 também, para ver o que acontece.
      `--spring.kafka.listener.concurrency=${modo === 'vazao' ? CONSUMIDORES : 3}`],
  },
};

async function ligar(nome) {
  const servico = servicos[nome];
  const log = openSync(path.join(SAIDA, `${nome}.log`), 'a');
  servico.processo = spawn(path.join(process.env.JAVA_HOME, 'bin', 'java'), ['-jar', servico.jar, ...servico.ajustes,
    '--spring.docker.compose.enabled=false', '--spring.datasource.username=prova', '--spring.datasource.password=prova',
    '--spring.rabbitmq.host=localhost', '--spring.rabbitmq.port=5675', '--spring.rabbitmq.username=notificacoes',
    '--spring.rabbitmq.password=notificacoes', '--spring.kafka.bootstrap-servers=localhost:9095'],
  { stdio: ['ignore', log, log], env: { ...process.env, CARTEIRA_TOKEN_CHAVE_PRIVADA: chavePrivada } });
  for (const limite = Date.now() + 90_000; Date.now() < limite; await esperar(300)) {
    if (servico.processo.exitCode !== null) break;
    // Qualquer resposta HTTP serve: queremos saber se o programa ligou, e não se tudo em volta está saudável.
    if (await fetch(`${servico.url}/actuator/health`).then(() => true, () => false)) return;
  }
  throw new Error(`${nome} não ligou. Veja prova/saida/${nome}.log`);
}

/** SIGKILL: morre na hora, sem se despedir de ninguém, como numa falta de energia. O Ctrl+C seria educado demais. */
async function matar(nome) {
  const { processo } = servicos[nome];
  if (!processo || processo.exitCode !== null || processo.signalCode !== null) return;
  const morreu = new Promise((avisar) => processo.once('exit', avisar));
  processo.kill('SIGKILL');
  await morreu;
}

// ------------------------------------------------------------------------------------------------------- quem paga

async function pedir(caminho, corpo, cabecalhos = {}) {
  const resposta = await fetch(URL_CARTEIRA + caminho, {
    method: 'POST', body: JSON.stringify(corpo), signal: AbortSignal.timeout(10_000),
    headers: { 'Content-Type': 'application/json', ...cabecalhos },
  });
  const texto = await resposta.text();
  return { status: resposta.status, dados: texto ? JSON.parse(texto) : null };
}

async function criarPessoa(numero) {
  const email = `pessoa-${numero}@exemplo.com`;
  const senha = 'senha-da-prova';
  const { status, dados } = await pedir('/usuarios',
    { tipo: 'COMUM', nome: `Pessoa ${numero}`, documento: cpf(numero), email, senha });
  if (status !== 201) throw new Error(`O cadastro devolveu ${status}`);
  const { dados: login } = await pedir('/login', { email, senha });
  return { id: dados.id, email, senha, headers: { Authorization: `Bearer ${login.token}` } };
}

/** Só um ADMIN deposita, e a carteira não promove ninguém: a primeira pessoa é promovida direto no banco da prova. */
async function depositarParaTodos(pessoas) {
  const [{ id, email, senha }] = pessoas;
  await consultar('carteira', `UPDATE usuario SET papel = 'ADMIN' WHERE id = ${Number(id)}`);
  const { dados: login } = await pedir('/login', { email, senha }); // o papel só vai no token do próximo login
  const headers = { Authorization: `Bearer ${login.token}` };
  for (const pessoa of pessoas) {
    const { status } = await pedir(`/usuarios/${pessoa.id}/depositos`, { valor: DEPOSITO }, headers);
    if (status !== 200) throw new Error(`O depósito devolveu ${status}`);
  }
}

/** Um CPF fictício, com os dois dígitos verificadores certos: a carteira confere. */
function cpf(numero) {
  let base = String(123_456_000 + numero);
  for (let vez = 0; vez < 2; vez++) {
    const soma = [...base].reverse().reduce((total, digito, i) => total + digito * (i + 2), 0);
    base += soma % 11 < 2 ? 0 : 11 - (soma % 11);
  }
  return base;
}

const pagamentos = []; // { id, momento, demorou, tentativas }

/** Paga R$ 1. Sem resposta, insiste COM A MESMA CHAVE, como um aplicativo bem feito: pode já ter pago. */
async function pagar(pessoas) {
  const pagador = Math.floor(Math.random() * pessoas.length);
  const recebedor = (pagador + 1 + Math.floor(Math.random() * (pessoas.length - 1))) % pessoas.length;
  const chave = randomUUID();
  const momento = Date.now();
  for (let tentativas = 1; ; tentativas++) {
    const resposta = await pedir('/transfer', { value: 1, payer: pessoas[pagador].id, payee: pessoas[recebedor].id },
      { ...pessoas[pagador].headers, 'Idempotency-Key': chave }).catch(() => null);
    if (resposta?.status === 201) {
      pagamentos.push({ id: resposta.dados.id, momento, demorou: Date.now() - momento, tentativas });
      return;
    }
    if (resposta && resposta.status < 500) throw new Error(`/transfer devolveu ${resposta.status}`);
    if (tentativas === 60) throw new Error('um pagamento ficou 60 tentativas sem resposta');
    await esperar(500);
  }
}

// --------------------------------------------------------------------------------------------------------- a prova 1

async function provaDasQuedas(pessoas) {
  const quedas = []; // { nome, de, ate }
  const queda = async (nome, derrubar, segundos, religar) => {
    dizer(`QUEDA   ${nome}`);
    const de = Date.now();
    await derrubar();
    await esperar(segundos * 1000);
    await religar();
    quedas.push({ nome, de, ate: Date.now() });
    dizer(`voltou  ${nome}`);
    await esperar(3000); // um respiro antes da próxima
  };

  // O Java é lento logo depois de ligar. Estes pagamentos contam no resultado, mas não no tempo medido.
  for (let i = 0; i < 20; i++) await Promise.all(Array.from({ length: 10 }, () => pagar(pessoas)));
  const aquecimento = pagamentos.length;
  dizer(`aquecido, com ${aquecimento} pagamentos. Agora, 20 por segundo sem parar`);

  let pagando = true;
  const emAndamento = [];
  const clientes = (async () => {
    while (pagando) { // 20 por segundo, sem esperar os anteriores terminarem
      emAndamento.push(pagar(pessoas));
      await esperar(50);
    }
  })();

  await esperar(5000);
  await queda(`o ${broker}`, () => compose('kill', broker), 8, () => compose('start', '--wait', broker));
  await queda('o serviço de notificações', () => matar('notificacoes'), 3, () => ligar('notificacoes'));
  await queda('o serviço externo de avisos', () => { avisador.fora = true; }, 7, () => { avisador.fora = false; });
  await queda('o banco das notificações', () => compose('kill', 'banco-notificacoes'), 5,
    () => compose('start', '--wait', 'banco-notificacoes'));
  await queda('a carteira', () => matar('carteira'), 0, () => ligar('carteira'));
  pagando = false;
  await clientes;
  await Promise.all(emAndamento);
  dizer(`${pagamentos.length} pagamentos feitos. Esperando os avisos que faltam`);

  const parou = Date.now();
  await esperarAvisos();
  const recuperou = ((Date.now() - parou) / 1000).toFixed(0);

  // O que cada um diz: o cliente (recebeu 201), o banco da carteira (transferiu) e o banco das notificações (avisou).
  const pagos = await consultar('carteira', 'SELECT id FROM transferencia');
  const avisados = new Set(await consultar('notificacoes', 'SELECT transferencia_id FROM aviso WHERE enviado_em IS NOT NULL'));
  const semAviso = pagos.filter((id) => !avisados.has(id));
  const [saldo] = await consultar('carteira', 'SELECT sum(saldo) FROM conta');
  const [falhas] = await consultar('notificacoes', 'SELECT count(*) FROM falha');
  const repetidos = avisador.feitos - avisados.size;
  const clientesConferem = pagos.length === pagamentos.length
    && new Set(pagamentos.map((p) => p.id)).size === pagos.length;
  // Em duas quedas, a do serviço e a do banco, cada consumidor pode ser pego entre avisar e anotar, e repetir um aviso.
  // No Kafka, cada uma das 3 esperas tem os seus próprios 3 leitores, além dos 3 do tópico principal.
  const maximoDeRepetidos = 2 * (broker === 'kafka' ? 3 * 4 : CONSUMIDORES);

  const medidos = pagamentos.toSorted((a, b) => a.momento - b.momento).slice(aquecimento);
  const durante = ({ de, ate }) => medidos.filter((p) => p.momento >= de && p.momento < ate).map((p) => p.demorou);
  // Só os de antes da primeira queda. Entre uma e outra, tudo acabou de religar, e o tempo não é o normal.
  const normal = medidos.filter((p) => p.momento < quedas[0].de).map((p) => p.demorou);
  console.log(`
===== QUEDAS, com os eventos pelo ${broker} =====
pagamentos que o cliente viu dar certo   ${pagamentos.length}
transferências no banco da carteira      ${pagos.length}
transferências avisadas                  ${avisados.size}
SEM AVISO                                ${semAviso.length}
avisos repetidos                         ${repetidos}   (limite conhecido: até ${maximoDeRepetidos}, veja o README)
mensagens na tabela de falhas            ${falhas}
diferença no dinheiro                    R$ ${(saldo - PESSOAS * DEPOSITO).toFixed(2)}
último aviso atrasado saiu               ${recuperou} s depois do último pagamento

quanto o pagamento demorou, em 95% das vezes:
  antes das quedas                       ${p95(normal)} ms   (${normal.length} pagamentos)
${quedas.map((q) => `  sem ${q.nome}`.padEnd(41) + `${p95(durante(q))} ms   (${durante(q).length} pagamentos)`).join('\n')}
`);
  return semAviso.length === 0 && falhas === 0 && clientesConferem && saldo === PESSOAS * DEPOSITO
    && repetidos >= 0 && repetidos <= maximoDeRepetidos;
}

// --------------------------------------------------------------------------------------------------------- a prova 2

async function provaDaVazao(pessoas) {
  const TOTAL = 600;
  await matar('notificacoes');
  dizer(`notificações desligadas. Fazendo ${TOTAL} pagamentos, para acumular`);
  for (let feitos = 0; feitos < TOTAL; feitos += 10) {
    await Promise.all(Array.from({ length: 10 }, () => pagar(pessoas)));
  }
  while ((await consultar('carteira', 'SELECT count(*) FROM evento_de_saida WHERE publicado_em IS NULL'))[0] > 0) {
    await esperar(500);
  }
  dizer(`os ${TOTAL} eventos estão no ${broker}. Ligando as notificações com ${CONSUMIDORES} consumidores`);
  await ligar('notificacoes');
  await esperarAvisos();
  const segundos = (avisador.ultimo - avisador.primeiro) / 1000;
  console.log(`
===== VAZÃO, com os eventos pelo ${broker} =====
consumidores pedidos            ${CONSUMIDORES}
tempo de cada aviso             ${avisador.demora} ms
${TOTAL} avisos em                 ${segundos.toFixed(1)} s
avisos por segundo              ${(TOTAL / segundos).toFixed(1)}
trabalhando ao mesmo tempo      ${(TOTAL / segundos * avisador.demora / 1000).toFixed(1)}   (a conta: avisos por segundo x tempo de cada um)
`);
  return avisador.feitos === TOTAL;
}

// ------------------------------------------------------------------------------------------------------------ ajuda

/** Espera cada transferência ter o seu aviso anotado. Desiste depois de 70 s sem NENHUM aviso novo. */
async function esperarAvisos() {
  const [total] = await consultar('carteira', 'SELECT count(*) FROM transferencia');
  let antes = -1;
  // 70 s, porque o Kafka leva até 45 s para perceber um consumidor morto, e a maior espera de uma mensagem é de 30 s.
  for (let limite = Date.now() + 70_000; Date.now() < limite; await esperar(1000)) {
    const [feitos] = await consultar('notificacoes', 'SELECT count(*) FROM aviso WHERE enviado_em IS NOT NULL');
    if (feitos >= total) return;
    if (feitos > antes) limite = Date.now() + 70_000;
    antes = feitos;
  }
  dizer('70 s sem nenhum aviso novo, e ainda faltam');
}

/** O tempo que 95 de cada 100 pagamentos não passaram. A média esconderia os piores. */
function p95(tempos) {
  const ordenados = tempos.toSorted((a, b) => a - b);
  return ordenados[Math.ceil(ordenados.length * 0.95) - 1] ?? '-';
}

function conferirAntes() {
  if (!process.env.JAVA_HOME || !/version "(2[5-9]|[3-9]\d)/.test(
    spawnSync(path.join(process.env.JAVA_HOME, 'bin', 'java'), ['-version'], { encoding: 'utf8' }).stderr)) {
    throw new Error('Aponte o JAVA_HOME para o JDK 25 (veja o README)');
  }
  const kafkaNaCarteira = 'src/main/java/io/github/gabrielmartins7/carteira/outbox/EventoKafkaClient.java';
  if (!existsSync(path.join(CARTEIRA, kafkaNaCarteira))) {
    throw new Error(`Em ${CARTEIRA} não há a carteira com o Kafka. Falta um "git pull" lá?`);
  }
}

let limpou = false;
async function limpar() {
  if (limpou) return;
  limpou = true;
  dizer('desligando e apagando tudo o que a prova criou');
  await matar('carteira');
  await matar('notificacoes');
  falsos.close();
  falsos.closeAllConnections();
  await compose('down', '-v');
}
process.on('SIGINT', () => limpar().finally(() => process.exit(130))); // Ctrl+C no meio também limpa

let aprovado = false;
try {
  conferirAntes();
  mkdirSync(SAIDA, { recursive: true });
  for (const nome of Object.keys(servicos)) openSync(path.join(SAIDA, `${nome}.log`), 'w'); // zera os logs
  dizer('empacotando os dois serviços');
  empacotar('a carteira', CARTEIRA);
  empacotar('as notificações', API);
  dizer('ligando os containers');
  await compose('down', '-v'); // sobras de uma prova interrompida
  await compose('up', '-d', '--wait');
  await new Promise((pronto) => falsos.listen(PORTA_FALSOS, '127.0.0.1', pronto));
  dizer('ligando os dois serviços');
  await Promise.all([ligar('carteira'), ligar('notificacoes')]);
  const pessoas = await Promise.all(Array.from({ length: PESSOAS }, (_, i) => criarPessoa(i)));
  await depositarParaTodos(pessoas);
  dizer(`${PESSOAS} pessoas criadas, com R$ ${DEPOSITO} cada`);
  aprovado = modo === 'quedas' ? await provaDasQuedas(pessoas) : await provaDaVazao(pessoas);
  const alertas = readFileSync(path.join(SAIDA, 'notificacoes.log'), 'utf8').split('\n')
    .filter((linha) => /ALERTA|voltou ao normal/.test(linha)).map((linha) => '  ' + linha.replace(/^.*? : /, ''));
  console.log(`o vigia disse:\n${alertas.join('\n') || '  nada'}\n\n${aprovado ? 'APROVADO' : 'REPROVADO'}\n`);
}
catch (erro) {
  console.error(`\nA prova parou: ${erro.message}\n`);
}
finally {
  await limpar();
}
process.exitCode = aprovado ? 0 : 1;
