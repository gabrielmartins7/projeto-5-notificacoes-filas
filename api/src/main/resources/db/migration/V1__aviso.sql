-- A MEMÓRIA do serviço: quais eventos já viraram aviso.
--
-- O problema: a fila garante "pelo menos uma vez", e não "exatamente uma". A mesma mensagem pode chegar de novo quando
--   a carteira a publica duas vezes, porque caiu antes de anotar que publicou;
--   a conexão com o RabbitMQ cai antes do ack, e ele entrega de novo.
-- Sem memória, cada entrega vira um aviso, e a pessoa pensa que recebeu dois pagamentos.
--
-- Exemplo:
--   evento_id | transferencia_id | reservado_ate | enviado_em
--   7c9e...   |               41 | 10:00:25      | 10:00:02     já avisado: se chegar de novo, é ignorado
--   a1b2...   |               42 | 10:00:30      |              alguém está avisando agora; vale até 10:00:30
--   f3d4...   |               43 | 09:58:00      |              não avisou, e a reserva venceu: pode tentar
CREATE TABLE aviso (
    -- Quem gera é a carteira, uma vez por evento. A cópia da mensagem traz o MESMO número, e é assim que a reconhecemos.
    -- PRIMARY KEY = o banco só aceita uma linha por evento, mesmo com dois consumidores gravando no mesmo instante.
    evento_id        UUID        PRIMARY KEY,
    -- Só para investigar. Não há FOREIGN KEY: a tabela de transferências está em outro banco, o da carteira.
    transferencia_id BIGINT      NOT NULL,
    reservado_ate    TIMESTAMPTZ NOT NULL,
    -- Nulo = ainda não foi enviado.
    enviado_em       TIMESTAMPTZ
);
