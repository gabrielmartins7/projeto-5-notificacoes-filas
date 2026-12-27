-- Para a limpeza achar os avisos antigos sem ler a tabela inteira.
--
-- Por que reservado_ate, e não enviado_em? As duas ficam a segundos uma da outra, e reservado_ate nunca é nula: serve
-- também para o evento que nunca chegou a ser avisado, que de outro jeito ficaria aqui para sempre.
CREATE INDEX ix_aviso_reservado_ate ON aviso (reservado_ate);
