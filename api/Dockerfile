# Receita da imagem da API. Dois estágios: o primeiro compila, o segundo só roda.
# O que fica no primeiro (Maven, código-fonte) não vai para a imagem final.

# Bibliotecas do Maven já baixadas por alguém. Aqui, vazio: na sua máquina, o Maven baixa o que faltar.
# A esteira troca este estágio pela pasta dela, com --build-context. Sem isso, o Maven Central recusa às vezes (429).
FROM scratch AS bibliotecas

# ---------------------------------------------------------------- Estágio 1: compila
# A mesma versão do .mvn/wrapper: outra versão procuraria arquivos diferentes e baixaria tudo de novo.
FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src

# Duas pastas emprestadas, que não entram na imagem:
#   type=cache  onde o Maven guarda o que baixa. Sobrevive entre um build e outro: o segundo não baixa quase nada
#   type=bind   as "bibliotecas" lá de cima, só para leitura
# repo.local.tail = "não achou na primeira? Procure nesta antes de ir à internet"
# Sem os testes: eles precisam de Docker, e aqui dentro não há. Quem testa é a esteira.
RUN --mount=type=cache,target=/root/.m2/repository \
    --mount=type=bind,from=bibliotecas,target=/bibliotecas \
    mvn -B -q package -DskipTests -Dmaven.repo.local.tail=/bibliotecas

# Separa o .jar em pedaços: as bibliotecas mudam pouco, e o nosso código muda sempre.
RUN java -Djarmode=tools -jar target/*.jar extract --layers --launcher --destination partes

# ---------------------------------------------------------------- Estágio 2: roda
FROM eclipse-temurin:25-jre
WORKDIR /app

# Usuário comum: se alguém invadir a API, não vira administrador do container.
RUN useradd --system --uid 1001 app
USER app

# Do que menos muda para o que mais muda. Quando uma camada muda, as de baixo são refeitas.
COPY --from=build /app/partes/dependencies/ ./
COPY --from=build /app/partes/spring-boot-loader/ ./
COPY --from=build /app/partes/snapshot-dependencies/ ./
COPY --from=build /app/partes/application/ ./

EXPOSE 8081

# Formato de lista: o Java recebe direto o aviso de desligar (docker stop) e termina o que está fazendo.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "org.springframework.boot.loader.launch.JarLauncher"]
