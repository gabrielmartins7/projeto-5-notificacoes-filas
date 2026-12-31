-- Em qual celular cada pessoa está, para o aviso chegar nele.
--
-- Exemplo:
--   fid         | usuario_id | visto_em
--   cXyz...     |          1 | hoje, 10:00      a Ana, no celular dela
--   dAbc...     |          1 | ontem, 20:00     a Ana, no tablet: ela recebe nos dois
--   eDef...     |          3 | hoje, 09:00      o João
CREATE TABLE aparelho (
    -- O endereço do app naquele celular, dado pelo Firebase.
    -- PRIMARY KEY no fid, e não em (fid, usuario_id): é isto que garante UM dono por celular.
    fid        TEXT        PRIMARY KEY,
    -- O id na carteira. Sem FOREIGN KEY: ela mora em outro banco.
    usuario_id BIGINT      NOT NULL,
    visto_em   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- "Quais são os celulares desta pessoa?", a pergunta feita a cada aviso.
CREATE INDEX ix_aparelho_usuario ON aparelho (usuario_id, visto_em DESC);
