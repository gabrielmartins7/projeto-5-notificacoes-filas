# RabbitMQ ou Kafka?

Este projeto faz a mesma coisa com os dois. A diferença cabe em uma frase: **o RabbitMQ distribui tarefas, e o Kafka guarda uma história.**

## A escolha

| Pergunte | Se sim |
|---|---|
| É um trabalho para alguém fazer uma vez e esquecer (enviar e-mail, gerar PDF)? | RabbitMQ |
| O trabalho é lento, e quero aumentar os consumidores quando a fila cresce? | RabbitMQ |
| Preciso de esperas, prioridade ou rotas diferentes por mensagem? | RabbitMQ |
| Vários sistemas leem os mesmos eventos, cada um no seu ritmo? | Kafka |
| Um sistema que ainda não existe vai precisar dos eventos de ontem? | Kafka |
| A ordem dos eventos de uma mesma pessoa ou conta importa? | Kafka |
| São dezenas de milhares de eventos por segundo? | Kafka |
| Não tenho certeza, e é um sistema só? | RabbitMQ, por ser mais simples de operar |

**Para estes avisos, eu escolheria o RabbitMQ**: é tarefa lenta, de um interessado só, e a ordem não importa. O Kafka passaria a valer quando outros sistemas, como antifraude e relatórios, quisessem os mesmos eventos.

## O que medimos aqui

Os números são de uma máquina de desenvolvimento, com um servidor de cada broker. Servem para comparar os dois neste projeto, e não para dizer quanto cada um aguenta.

| | RabbitMQ | Kafka |
|---|---|---|
| Avisos perdidos em cinco quedas | 0 de 1.493 | 0 de 1.547 |
| Avisos repetidos nas mesmas quedas | 4 | 3 |
| 600 avisos acumulados, 10 consumidores, 300 ms cada | **19 s** | **82 s** |
| Primeira mensagem depois de o consumidor morrer e religar | 0,3 s | 33 s |

- **Por que 82 s?** São 3 partições, e cada uma tem um leitor por grupo. Sete dos dez consumidores ficaram parados. Além disso, as mensagens se dividem pela chave, e não por igual: foram 255, 224 e 121. A partição mais cheia decide quando tudo termina.
- **Por que 33 s?** O RabbitMQ percebe na hora que a conexão caiu e devolve as mensagens. O Kafka espera até 45 s por um sinal do consumidor que morreu, antes de dar as partições dele a outro. Dá para diminuir, com o risco de expulsar quem só está lento.
- **O pagamento não atrasa.** Com o broker fora, 95% dos pagamentos levaram até 32 ms (RabbitMQ) e 38 ms (Kafka). Antes das quedas eram 37 e 38 ms: o evento só sai depois.

## O que é igual nos dois

- A mensagem pode chegar mais de uma vez. Sem a tabela `aviso`, os dois repetiriam avisos.
- Sem o outbox na carteira, os dois perderiam eventos quando o broker cai. Trocar de broker não conserta isso.
- Mensagem com defeito precisa sair do caminho das outras e ir para onde uma pessoa a veja.

## O preço de cada um

| | RabbitMQ | Kafka |
|---|---|---|
| Consumidor parado por muito tempo | a fila cresce até encher o disco | perde o que passou da retenção (aqui, 7 dias) |
| Ler de novo | não dá: foi apagada | é só voltar a posição do grupo |
| Aumentar o paralelismo | ligar mais consumidores | criar partições, o que muda a partição de cada chave |
| Tentar de novo mais tarde | uma fila com prazo | outros tópicos, e a ordem se perde |
| Com um servidor só, falta de energia | grava em disco antes de confirmar | pode perder os últimos segundos: a segurança vem das cópias em outros servidores |

A última linha não foi testada aqui: a prova mata o processo, e não a máquina. Em produção, os dois usam pelo menos três servidores.

## Como repetir as medidas

```bash
node prova/prova.mjs quedas rabbitmq    # uns 3 minutos
node prova/prova.mjs quedas kafka       # uns 4 minutos
node prova/prova.mjs vazao rabbitmq     # 1 minuto e meio
node prova/prova.mjs vazao kafka        # 3 minutos
```
