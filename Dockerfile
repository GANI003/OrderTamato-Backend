FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY maven-settings.xml pom.xml ./
RUN mvn -s maven-settings.xml -B -q dependency:go-offline || true
COPY src ./src
RUN mvn -s maven-settings.xml -B -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 app
COPY --from=build /app/target/*.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "/app/app.jar"]
