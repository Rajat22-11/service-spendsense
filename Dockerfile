FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

COPY pom.xml .
COPY src ./src

# Maven Central answers 429 to the shared addresses of hosted builders, so dependencies come from Google's copy of it.
RUN mkdir -p /root/.m2 && printf '%s' \
    '<settings><mirrors><mirror><id>google-central</id><mirrorOf>central</mirrorOf>' \
    '<url>https://maven-central.storage-download.googleapis.com/maven2/</url></mirror></mirrors></settings>' \
    > /root/.m2/settings.xml

RUN mvn -B -DskipTests clean package

FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

RUN addgroup -S app && adduser -S app -G app

COPY --from=build --chown=app:app /app/target/service-spendsense-0.0.1-SNAPSHOT.jar app.jar

USER app

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java -Dserver.port=${PORT:-8080} -jar app.jar"]
