FROM maven:3-eclipse-temurin-25-noble AS build

WORKDIR /app

COPY pom.xml .

RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked mvn dependency:go-offline -B

COPY src ./src

RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked mvn clean package -DskipTests -B

FROM eclipse-temurin:25-jre-noble

RUN apt-get update && apt-get install -y --only-upgrade login passwd && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

RUN groupadd --system appgroup && \
    useradd --system --gid appgroup appuser

USER appuser

EXPOSE 8200

ENTRYPOINT ["java", "-jar", "app.jar"]