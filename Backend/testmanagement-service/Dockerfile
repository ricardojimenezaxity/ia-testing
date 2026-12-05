FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /home/app
COPY . ./
RUN mvn -f /home/app/pom.xml clean package
FROM eclipse-temurin:21-jre
ENV JAR_FILE=/home/app/axity.testmanagement-api/target/*.jar
COPY --from=build ${JAR_FILE} /app.jar

ENV TZ=America/Mexico_City
EXPOSE 9090

ENTRYPOINT ["java","-Djava.security.egd=file:/dev/./urandom","-jar","/app.jar","--spring.profiles.active=local" ]