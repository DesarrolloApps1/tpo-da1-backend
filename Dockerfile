# Imagen de la API (docker compose y Render): compila con el wrapper y corre la distribución
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY . .
# gradlew puede venir con CRLF desde un checkout en Windows
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew installDist --no-daemon

FROM eclipse-temurin:21-jre
COPY --from=build /app/build/install/tpo-da1-backend /app
EXPOSE 8080
CMD ["/app/bin/tpo-da1-backend"]
