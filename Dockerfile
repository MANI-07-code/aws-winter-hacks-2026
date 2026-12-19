FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -DskipTests dependency:go-offline
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -Dmaven.test.skip=true package \
    && cp target/sheltertrust-*.jar /build/sheltertrust.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S sheltertrust && adduser -S -G sheltertrust sheltertrust
WORKDIR /app
COPY --from=build /build/sheltertrust.jar /app/sheltertrust.jar
USER sheltertrust
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=65.0", "-jar", "/app/sheltertrust.jar"]
