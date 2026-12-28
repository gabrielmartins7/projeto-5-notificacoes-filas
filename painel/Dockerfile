# Receita da imagem do painel. O Node só compila. Quem entrega as páginas é o nginx, um servidor web.

# ---------------------------------------------------------------- Estágio 1: compila
FROM node:24.24-alpine AS build
WORKDIR /app
# Só estes dois primeiro: enquanto não mudarem, o Docker reaproveita o "npm ci" e não baixa nada.
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# ---------------------------------------------------------------- Estágio 2: entrega
# "unprivileged" = o nginx já como usuário comum. Por isso a porta é 8080: abaixo de 1024, só o administrador.
FROM nginxinc/nginx-unprivileged:1.31-alpine
# Ao ligar, a imagem troca ${CARTEIRA_URL} e ${NOTIFICACOES_URL} pelos valores do ambiente.
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist/painel/browser /usr/share/nginx/html
EXPOSE 8080
