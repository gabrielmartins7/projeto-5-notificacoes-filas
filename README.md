# Notificações

Serviço que avisa quem recebeu uma transferência da [carteira digital](https://github.com/gabrielmartins7/projeto-4-carteira-digital), sem perder avisos quando algo cai. Projeto de estudo, em construção, com dados fictícios.

**Stack:** Java 25, Spring Boot 4, RabbitMQ 4 e Testcontainers. Depois entram PostgreSQL, Kafka e Angular.

## O que o serviço precisa garantir

1. Desligar o RabbitMQ durante uma transferência não perde o aviso.
2. A mesma mensagem entregue duas vezes não gera dois avisos.
3. Uma mensagem com defeito não trava as outras, e dá para reprocessá-la depois.

A primeira já vale: a carteira guarda o evento no banco dela e só o marca como enviado quando o RabbitMQ confirma. As outras duas estão em construção.

## Como funciona

1. A carteira publica `transferencia.feita` no exchange `carteira.eventos`.
2. A mensagem espera na fila `notificacoes.transferencia-feita` até ser tratada, mesmo com este serviço desligado.
3. Quatro consumidores chamam o [serviço de avisos do desafio do PicPay](https://util.devi.tools/api/v1/notify), que falha de propósito: até 4 tentativas, com espera crescente.
4. Só depois disso a mensagem sai da fila. Se o serviço cair no meio, ela volta.

Limites conhecidos: depois da quarta falha, o aviso é descartado; e uma queda entre avisar e confirmar gera um aviso repetido.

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
