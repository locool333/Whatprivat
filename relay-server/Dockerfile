FROM eclipse-temurin:17-jdk-alpine AS build
WORKDIR /src
COPY RelayServerMain.java .
RUN javac -O RelayServerMain.java

FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S relay && adduser -S -G relay relay
WORKDIR /app
COPY --from=build /src/RelayServerMain*.class ./
USER relay
EXPOSE 8080
ENV RELAY_BIND_HOST=0.0.0.0 \
    RELAY_PORT=8080 \
    RELAY_QUEUE_TTL_SECONDS=600
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-Xmx128m", "-cp", "/app", "RelayServerMain"]
