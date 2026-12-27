# Notificações

Serviço que avisa quem recebeu uma transferência da [carteira digital](https://github.com/gabrielmartins7/projeto-4-carteira-digital), sem perder avisos quando algo cai. Projeto de estudo, em construção, com dados fictícios.

**Stack:** Java 25, Spring Boot 4, RabbitMQ 4, PostgreSQL 18 e Testcontainers. Depois entram Kafka e Angular.

## O que o serviço precisa garantir

1. Desligar o RabbitMQ durante uma transferência não perde o aviso.
2. A mesma mensagem entregue duas vezes não gera dois avisos.
3. Uma mensagem com defeito não trava as outras, e dá para reprocessá-la depois.

A primeira já vale: a carteira guarda o evento no banco dela e só o marca como enviado quando o RabbitMQ confirma. A segunda também: este serviço lembra, no banco dele, os eventos que já avisou. Da terceira, falta reprocessar.

## Como funciona

1. A carteira publica `transferencia.feita` no exchange `carteira.eventos`.
2. A mensagem espera na fila `notificacoes.transferencia-feita` até ser tratada, mesmo com este serviço desligado.
3. Quatro consumidores **reservam** o evento no banco, pelo `eventoId`, e só então avisam. Repetido é ignorado; se outra cópia está sendo tratada agora, esta espera.
4. Para avisar, chamam o [serviço de avisos do desafio do PicPay](https://util.devi.tools/api/v1/notify), que falha de propósito: até 4 tentativas, com espera crescente.
5. Falha passageira (serviço ou banco fora, 504): a mensagem espera 30 s, 5 min e 30 min, e a cada volta tenta de novo.
6. Falha definitiva (JSON quebrado, pedido recusado) ou esperas esgotadas: vai para a fila de erros, com o motivo no header.
7. Só depois disso a mensagem sai da fila principal. Se o serviço cair no meio, ela volta.

| Fila | Para quê |
|---|---|
| `notificacoes.transferencia-feita` | a principal |
| `....espera-30s`, `....espera-300s`, `....espera-1800s` | salas de espera: a mensagem vence e volta sozinha à principal |
| `....erros` | o que precisa de alguém olhando |

### O contrato do evento

Quem define o formato é a carteira, com um [exemplo oficial](https://github.com/gabrielmartins7/projeto-4-carteira-digital/blob/main/exemplos/eventos/transferencia-feita-v1.json). Os testes daqui leem uma cópia dele. Campo desconhecido é ignorado, mensagem sem `versao` vale como 1, e versão desconhecida vai para a fila de erros.

### O rastreio

Cada linha do log traz, entre colchetes, o número do pedido HTTP que começou tudo, na carteira. Ele vem no `correlation_id` da mensagem e acompanha as esperas e a fila de erros. O log não tem valor nem dados de pessoas, só o id da transferência.

Limites conhecidos:

- Se o serviço cair depois de avisar e antes de anotar no banco, o aviso sai de novo. O serviço externo não aceita uma chave de idempotência, então dá para diminuir esse intervalo, não eliminá-lo.
- Uma mensagem que derrube o serviço 20 vezes seguidas é apagada pelo RabbitMQ.
- A tabela `aviso` só cresce: ainda não há limpeza dos registros antigos.

## Como rodar

Precisa do **JDK 25** no `JAVA_HOME` e do **Docker** ligado.

```bash
cd api
docker compose up -d       # RabbitMQ e PostgreSQL
./mvnw spring-boot:run      # no Windows: .\mvnw.cmd spring-boot:run
```

- Saúde do serviço: http://localhost:8081/actuator/health
- Painel do RabbitMQ: http://localhost:15672 (usuário e senha `notificacoes`, só nesta máquina)

## Testes

```bash
./mvnw verify               # sobe um RabbitMQ e um PostgreSQL descartáveis com Testcontainers
```
