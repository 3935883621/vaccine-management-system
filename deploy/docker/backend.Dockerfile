FROM --platform=$BUILDPLATFORM maven:3-eclipse-temurin-25-noble AS build
WORKDIR /build
COPY backend/pom.xml ./pom.xml
COPY backend/src ./src
# Runtime credentials are imported from the mounted config tree, never baked into images.
RUN sed -i 's/^    username: .*/    username: ${MYSQL_USER:vaccine}/; s/^    password: .*/    password: ${MYSQL_PASSWORD:}/; s/^  secret: .*/  secret: ${JWT_SECRET:}/' src/main/resources/application.yml \
    && mvn -B -DskipTests package

FROM eclipse-temurin:25-jre-noble
LABEL org.opencontainers.image.source="https://github.com/3935883621/vaccine-management-system"
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /app/runtime/simple \
    && chown -R 10001:10001 /app
COPY --from=build --chown=10001:10001 /build/target/vaccine-backend-0.0.1-SNAPSHOT.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
