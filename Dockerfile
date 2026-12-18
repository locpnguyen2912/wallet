# nexxo-fp: 490732eb
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src/main src/main
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-alpine
COPY --from=build /app/target/*.jar /wallet.jar
USER 10001:10001
ENTRYPOINT ["java","-jar","/wallet.jar"]
