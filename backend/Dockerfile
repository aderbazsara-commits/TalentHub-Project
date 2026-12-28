FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src src
RUN mvn -q package -DskipTests

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/*.jar /app.jar
RUN mkdir -p /data/uploads && chown -R 1001 /data
WORKDIR /data
USER 1001
EXPOSE 3001
ENTRYPOINT ["java","-jar","/app.jar"]
