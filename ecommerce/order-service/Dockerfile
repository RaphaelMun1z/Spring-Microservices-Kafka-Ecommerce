FROM maven:3-eclipse-temurin-25-noble AS build

WORKDIR /app

COPY pom.xml .

RUN mvn dependency:go-offline -B

COPY src ./src

RUN mvn clean package -DskipTests -B

FROM eclipse-temurin:25-jre-noble

WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

RUN groupadd --system appgroup && \
    useradd --system --gid appgroup appuser

USER appuser

EXPOSE 8300

ENTRYPOINT ["java", "-jar", "app.jar"]