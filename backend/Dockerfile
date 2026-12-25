FROM maven:3.9.11-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S financialos && adduser -S financialos -G financialos
COPY --from=build /workspace/target/financial-os-api-0.1.0-SNAPSHOT.jar /app/app.jar
USER financialos
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
