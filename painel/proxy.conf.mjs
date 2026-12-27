// Proxy do servidor de desenvolvimento (ng serve).
//
// A tela roda na 4300 e conversa com DOIS serviços. Porta diferente é "origem" diferente, e o navegador bloquearia as
// respostas (regra de CORS). Então ele só fala com a 4300, e o ng serve repassa, tirando o começo do caminho:
//   /api/carteira/login        -> http://localhost:8080/login     só para entrar
//   /api/notificacoes/falhas   -> http://localhost:8081/falhas    todo o resto
//
// O começo diferente resolve outro problema: /falhas é também um endereço DA TELA. Sem ele, recarregar a página
// mostraria o JSON da API. Em produção, quem faz este papel é o servidor web (nginx, por exemplo).
export default {
  '/api/carteira': {
    target: process.env.CARTEIRA_URL ?? 'http://localhost:8080',
    pathRewrite: { '^/api/carteira': '' },
  },
  '/api/notificacoes': {
    target: process.env.NOTIFICACOES_URL ?? 'http://localhost:8081',
    pathRewrite: { '^/api/notificacoes': '' },
  },
};
