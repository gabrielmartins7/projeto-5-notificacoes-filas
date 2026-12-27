# Notificações

Serviço que avisa quem recebeu uma transferência da [carteira digital](https://github.com/gabrielmartins7/projeto-4-carteira-digital), sem perder avisos quando algo cai. Projeto de estudo, em construção, com dados fictícios.

**Stack:** Java 25, Spring Boot 4, RabbitMQ 4 e Testcontainers. Depois entram PostgreSQL, Kafka e Angular.

## O que o serviço precisa garantir

1. Desligar o RabbitMQ durante uma transferência não perde o aviso.
2. A mesma mensagem entregue duas vezes não gera dois avisos.
3. Uma mensagem com defeito não trava as outras, e dá para reprocessá-la depois.

A primeira já vale: a carteira guarda o evento no banco dela e só o marca como enviado quando o RabbitMQ confirma. Da terceira, falta reprocessar. A segunda está em construção.

## Como funciona

1. A carteira publica `transferencia.feita` no exchange `carteira.eventos`.
2. A mensagem espera na fila `notificacoes.transferencia-feita` até ser tratada, mesmo com este serviço desligado.
3. Quatro consumidores chamam o [serviço de avisos do desafio do PicPay](https://util.devi.tools/api/v1/notify), que falha de propósito: até 4 tentativas, com espera crescente.
4. Falha passageira (serviço fora, 504): a mensagem espera 30 s, 5 min e 30 min, e a cada volta tenta de novo.
5. Falha definitiva (JSON quebrado, pedido recusado) ou esperas esgotadas: vai para a fila de erros, com o motivo no header.
6. Só depois disso a mensagem sai da fila principal. Se o serviço cair no meio, ela volta.

| Fila | Para quê |
|---|---|
| `notificacoes.transferencia-feita` | a principal |
| `....espera-30s`, `....espera-300s`, `....espera-1800s` | salas de espera: a mensagem vence e volta sozinha à principal |
| `....erros` | o que precisa de alguém olhando |

Limites conhecidos: uma queda entre avisar e confirmar gera um aviso repetido; e uma mensagem que derrube o serviço 20 vezes seguidas é apagada pelo RabbitMQ.

## Como rodar

Precisa do **JDK 25** no `JAVA_HOME` e do **Docker** ligado.

```bash
cd api
./mvnw spring-boot:run      # no Windows: .\mvnw.cmd spring-boot:run
```

- Saúde do serviço: http://localhost:8081/actuator/health
- Painel do RabbitMQ: http://localhost:15672 (usuário e senha `notificacoes`, só nesta máquina)

## Testes

```bash
./mvnw verify               # sobe um RabbitMQ descartável com Testcontainers
```
