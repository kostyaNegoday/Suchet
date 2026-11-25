FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml ./
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/suchet.jar ./suchet.jar
RUN install -d -o 10001 -g 10001 /app/uploads
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/suchet.jar"]
