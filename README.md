# Notificações

Serviço que avisa quem recebeu uma transferência da [carteira digital](https://github.com/gabrielmartins7/projeto-4-carteira-digital), sem perder avisos quando algo cai. Projeto de estudo, em construção, com dados fictícios.

**Stack:** Java 25, Spring Boot 4, RabbitMQ 4 e Testcontainers. Depois entram PostgreSQL, Kafka e Angular.

## O que o serviço precisa garantir

1. Desligar o RabbitMQ durante uma transferência não perde o aviso.
2. A mesma mensagem entregue duas vezes não gera dois avisos.
3. Uma mensagem com defeito não trava as outras, e dá para reprocessá-la depois.

Nenhuma está pronta ainda.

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
