-- As mensagens que ninguém conseguiu tratar, para uma pessoa olhar e decidir.
--
-- Por que não ler direto da fila de erros? Porque fila serve para PASSAR mensagens, e não para consultar:
--   não dá para pedir "a falha número 7" nem "as de ontem", só a primeira da fila;
--   para olhar sem tirar, é preciso pegar e devolver. A fila quorum conta as devoluções e, depois de 20, APAGA;
--   depois de tratada, a mensagem some, e não fica registro de quem fez o quê.
-- Então a fila de erros só entrega a mensagem aqui. Ela continua existindo porque o banco pode estar fora na hora da falha.
CREATE TABLE falha (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Dado pelo FalhaNoAvisoHandler. A fila pode entregar a mesma falha duas vezes, e este número evita a linha repetida.
    falha_id         UUID        NOT NULL CONSTRAINT uk_falha_falha_id UNIQUE,
    -- O corpo EXATO, byte a byte. Texto não serviria: uma mensagem com defeito pode nem ser texto válido.
    conteudo         BYTEA       NOT NULL,
    -- O "envelope", para devolver a mensagem à fila como ela chegou.
    content_type     TEXT,
    message_id       TEXT,
    rastreio_id      TEXT,
    motivo           TEXT        NOT NULL,
    -- Quantas vezes ela falhou antes de vir para cá: 1 = defeito, direto; 4 = passou pelas três esperas.
    rodadas          INT         NOT NULL,
    falhou_em        TIMESTAMPTZ NOT NULL,
    -- Nulos = pendente. Preenchidos = quem devolveu à fila, e quando. A linha não é apagada: é o histórico.
    reprocessada_em  TIMESTAMPTZ,
    -- O id do usuário na carteira. Sem FOREIGN KEY: ele mora em outro banco.
    reprocessada_por BIGINT,
    CONSTRAINT ck_falha_reprocessada CHECK ((reprocessada_em IS NULL) = (reprocessada_por IS NULL))
);

-- Índice parcial, como no outbox da carteira: só as pendentes, que são poucas e são as mais procuradas.
CREATE INDEX ix_falha_pendente ON falha (id) WHERE reprocessada_em IS NULL;
