# Notificações

[![CI](https://github.com/gabrielmartins7/projeto-5-notificacoes-filas/actions/workflows/ci.yml/badge.svg)](https://github.com/gabrielmartins7/projeto-5-notificacoes-filas/actions/workflows/ci.yml)

Serviço que avisa quem recebeu uma transferência da [carteira digital](https://github.com/gabrielmartins7/projeto-4-carteira-digital), sem perder avisos quando algo cai. Projeto de estudo, com dados fictícios.

**Stack:** Java 25, Spring Boot 4, RabbitMQ 4, Kafka 4, PostgreSQL 18, Testcontainers e Angular 22.

## O que o serviço precisa garantir

1. Desligar o RabbitMQ ou o Kafka durante uma transferência não perde o aviso.
2. A mesma mensagem entregue duas vezes não gera dois avisos.
3. Uma mensagem com defeito não trava as outras, e dá para reprocessá-la depois.

A primeira já vale: a carteira guarda o evento no banco dela e só o marca como enviado quando o RabbitMQ ou o Kafka confirma. A segunda também: este serviço lembra, no banco dele, os eventos que já avisou. A terceira também: a falha fica guardada, e o administrador a reprocessa pelo painel.

## Como funciona

1. A carteira publica `transferencia.feita` no exchange `carteira.eventos`.
2. A mensagem espera na fila `notificacoes.transferencia-feita` até ser tratada, mesmo com este serviço desligado.
3. Quatro consumidores **reservam** o evento no banco, pelo `eventoId`, e só então avisam. Repetido é ignorado; se outra cópia está sendo tratada agora, esta espera.
4. Para avisar, chamam o [serviço de avisos do desafio do PicPay](https://util.devi.tools/api/v1/notify), que falha de propósito: até 4 tentativas, com espera crescente. Ou mandam uma [notificação ao celular](#o-aviso-no-celular).
5. Falha passageira (serviço ou banco fora, 504): a mensagem espera 30 s, 5 min e 30 min, e a cada volta tenta de novo.
6. Falha definitiva (JSON quebrado, pedido recusado) ou esperas esgotadas: vai para a fila de erros, com o motivo no header.
7. Só depois disso a mensagem sai da fila principal. Se o serviço cair no meio, ela volta.

| Fila | Para quê |
|---|---|
| `notificacoes.transferencia-feita` | a principal |
| `....espera-30s`, `....espera-300s`, `....espera-1800s` | salas de espera: a mensagem vence e volta sozinha à principal |
| `....erros` | passagem: daqui a mensagem vai para a tabela `falha`, e espera na fila se o banco estiver fora |

### As falhas

Quem tem o papel `ADMIN` na carteira consulta e reprocessa. O login é o de lá: este serviço só confere o token, com a chave pública dela, e não guarda usuário nem senha.

| Chamada | Resposta |
|---|---|
| `GET /falhas?situacao=PENDENTE&tamanho=20&antesDe=57` | `200` com as mais novas primeiro e o `proximo`, para usar em `antesDe`; `400` |
| `GET /falhas/{id}` | `200` com o conteúdo da mensagem; `404` |
| `POST /falhas/{id}/reprocessar` | `202`: a mensagem voltou para a fila; `404`; `409` se já foi reprocessada; `503` se a fila não confirmou |

Sem token, `401`; sem o papel, `403`. Reprocessar algo já avisado não avisa de novo. O que continua com defeito volta como outra falha.

### O mesmo fluxo pelo Kafka

O serviço ouve os dois brokers ao mesmo tempo. Quem escolhe por onde o evento sai é a carteira, com `CARTEIRA_OUTBOX_BROKER=kafka`. A regra "um evento, um aviso" é a mesma, então dá para trocar com os serviços no ar: um evento que venha pelos dois lados gera um aviso só.

| | RabbitMQ | Kafka |
|---|---|---|
| Depois de lida, a mensagem | é apagada | continua lá por 7 dias, e pode ser relida |
| Quem falhou espera | numa fila com prazo | num tópico `...-retry-30000`, `-300000` ou `-1800000` |
| Sem conserto, vai para | a fila `....erros` | o tópico `...-dlt` |
| Quantas ao mesmo tempo | quantos consumidores houver (aqui, 4) | até uma por partição (aqui, 3) |
| Ordem | não garantida | mantida para o mesmo recebedor, menos para quem falhou e tenta de novo |

Quando usar cada um, com as medidas deste projeto: [RabbitMQ ou Kafka?](docs/rabbitmq-ou-kafka.md)

As falhas dos dois vão para a mesma tabela. O reprocessar sempre usa a fila do RabbitMQ: devolver ao tópico entregaria o evento de novo a todos os outros sistemas que o leem.

Para reler o tópico inteiro, desligue o serviço e volte a posição do grupo:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --group notificacoes --topic carteira.transferencia.feita --reset-offsets --to-earliest --execute
```

### O painel

A pasta `painel/` tem a tela dessas falhas: entrar, listar, ver a mensagem e reprocessar.

- O navegador só fala com o endereço do painel, e o servidor repassa para a carteira e para esta API: em desenvolvimento, o do Angular; em container, o nginx. Por isso nenhuma das duas precisa liberar CORS.
- O token fica só na memória da aba, longe do `localStorage`, que qualquer script da página consegue ler. O preço: recarregar a página pede login de novo.
- Quem protege os dados é a API. O painel só esconde o que não adiantaria mostrar.

### O aviso no celular

Com `NOTIFICACOES_AVISO_CANAL=celular`, o aviso vira uma notificação no [app da carteira](https://github.com/gabrielmartins7/projeto-6-app-flutter), pelo Firebase (FCM). As esperas, a fila de erros e a regra "um evento, um aviso" são as mesmas.

| Chamada | Resposta |
|---|---|
| `PUT /aparelhos/{fid}` | `204`: este celular agora é de quem mandou o token; `400`; `401` |
| `DELETE /aparelhos/{fid}` | `204`: não avisar mais essa pessoa aqui |

- **Um celular é de uma pessoa só**, a última que entrou nele. Quem garante é o banco, com a chave primária no `fid`.
- **O texto não tem valor nem nome:** a notificação aparece com a tela bloqueada e passa pelos servidores do Google.
- **Quem não tem celular registrado** conta como avisado: esperar não mudaria isso.

Precisa da chave de uma conta de serviço do Firebase, que é um segredo e fica **fora** do projeto. No PowerShell:

```powershell
$env:NOTIFICACOES_AVISO_CANAL = "celular"
$env:GOOGLE_APPLICATION_CREDENTIALS = "$HOME\.chaves\carteira-estudo.json"
.\mvnw.cmd spring-boot:run
```

### O contrato do evento

Quem define o formato é a carteira, com um [exemplo oficial](https://github.com/gabrielmartins7/projeto-4-carteira-digital/blob/main/exemplos/eventos/transferencia-feita-v1.json). Os testes daqui leem uma cópia dele. Campo desconhecido é ignorado, mensagem sem `versao` vale como 1, e versão desconhecida vai para a fila de erros.

### O rastreio

Cada linha do log traz, entre colchetes, o número do pedido HTTP que começou tudo, na carteira. Ele vem no `correlation_id` da mensagem e acompanha as esperas e a fila de erros. O log não tem valor nem dados de pessoas, só o id da transferência.

### O alerta e a limpeza

- **Fila crescendo:** a cada 30 s, o serviço conta as mensagens que esperam em cada broker, incluindo as que falharam e aguardam nova tentativa. Acima de 100 por duas medidas seguidas, escreve `ALERTA` no log, uma vez, e avisa quando normaliza.
- **Limpeza:** todo dia às 3h30, apaga os avisos com mais de 30 dias e as falhas reprocessadas há mais de 90. Falha pendente nunca é apagada. Os 30 dias têm que passar dos 7 do Kafka: senão, reler o tópico avisaria as pessoas de novo, e o serviço se recusa a ligar.

Limites conhecidos:

- Se o serviço cair depois de avisar e antes de anotar no banco, o aviso sai de novo. O serviço externo não aceita uma chave de idempotência, então dá para diminuir esse intervalo, não eliminá-lo.
- No celular, o aviso repetido substitui o anterior, em vez de aparecer outro. Com o app aberto, a barra de mensagem ainda aparece duas vezes.
- Quem sai do app sem internet continua recebendo naquele celular, até outra pessoa entrar nele.
- Uma mensagem que derrube o serviço 20 vezes seguidas é apagada pelo RabbitMQ.
- No Kafka, parado por mais de 7 dias, o serviço perde o que venceu. Na fila, a mensagem espera sem prazo.
- Os tópicos são criados quando o serviço liga. Se o Kafka estava fora nessa hora, é preciso reiniciar o serviço.
- O alerta é uma linha de log. Falta quem avise uma pessoa.
- As falhas são reprocessadas uma por uma, e não há como descartar a que não tem conserto.
- Nada aqui usa HTTPS, e as senhas dos containers são fictícias: não publique como está.

## Como rodar

Precisa do **JDK 25** no `JAVA_HOME` e do **Docker** ligado.

```bash
cd api
docker compose up -d       # RabbitMQ, Kafka e PostgreSQL
./mvnw spring-boot:run      # no Windows: .\mvnw.cmd spring-boot:run
```

O painel precisa do **Node 24**. Em outro terminal, com a API e a carteira ligadas:

```bash
cd painel
npm ci                      # baixa as dependências, nas versões exatas do package-lock.json
npm start
```

- Painel: http://localhost:4300, com uma conta `ADMIN` da carteira
- API das falhas: http://localhost:8081/falhas, com a [carteira](https://github.com/gabrielmartins7/projeto-4-carteira-digital) ligada na 8080
- Saúde do serviço: http://localhost:8081/actuator/health
- Painel do RabbitMQ: http://localhost:15672 (usuário e senha `notificacoes`, só nesta máquina)

Ou tudo em containers, só com o Docker, e com a carteira ligada na 8080:

```bash
cd api
docker compose --profile completo up --build
```

## Testes

```bash
cd api && ./mvnw verify               # sobe RabbitMQ, Kafka e PostgreSQL descartáveis com Testcontainers
cd painel && npm test -- --watch=false # telas, sessão e acessibilidade, com o servidor simulado
```

### A prova final

Com gente pagando sem parar, derruba o broker, este serviço, o serviço externo, o banco e a carteira, um de cada vez. No fim, compara os dois bancos: cada transferência tem que ter o seu aviso, e o dinheiro tem que fechar.

```bash
node prova/prova.mjs quedas rabbitmq   # ou kafka
```

Precisa do JDK 25, do Node 24, do Docker e da [carteira](https://github.com/gabrielmartins7/projeto-4-carteira-digital) na pasta ao lado. Tudo é descartável e usa portas próprias, com serviços externos falsos. Os logs ficam em `prova/saida/`.

Para saber se a prova reprova quando deve, estragamos a carteira de propósito, marcando os eventos como enviados sem esperar a confirmação: 278 de 1.672 transferências ficaram sem aviso, e ela reprovou.

### A esteira

Todo PR passa por quatro verificações: `segredos` procura senhas no histórico inteiro, `api` e `painel` rodam os testes, e `imagens` constrói as duas imagens e confere se funcionam juntas. As actions são fixadas pelo SHA, e o Dependabot abre um PR quando sai versão nova. A prova final não roda na esteira: ela precisa do código da carteira.
