# Take a Break · Backend

API REST de Take a Break en Ktor con PostgreSQL. Sirve el catálogo de comercios y premios y registra los canjes. Las pausas nunca llegan al servidor.

## Cómo correrlo

```bash
docker compose up -d   # Postgres local en el 5432
./gradlew run          # API en http://localhost:8080
```

Si el 5432 ya está ocupado:

```bash
DB_PORT=5433 docker compose up -d
DB_URL=jdbc:postgresql://localhost:5433/takeabreak ./gradlew run
```

Al arrancar crea las tablas y carga 5 comercios de ejemplo con sus premios. Variables de entorno: `PORT`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`. El `Dockerfile` es el que usa Render.

## Endpoints

| Endpoint | Uso | Estado |
|---|---|---|
| `POST /auth/google` | Recibe el token de Google y devuelve un token de sesión | TODO |
| `GET /rewards?since=` | Catálogo; con `since` (epoch millis) solo lo que cambió | Listo |
| `POST /redemptions` | Crea un canje con el UUID del teléfono. 201 nuevo, 200 repetido, 409 sin stock | TODO |
| `GET /redemptions/{id}` | Estado de un canje | Listo |

## Arquitectura

Las mismas capas que la app: `routes → service → repository (interfaz) → Exposed`.

```
com.takeabreak.api
 |- routes/    endpoints HTTP
 |- service/   reglas del caso de uso
 |- domain/    modelos e interfaces de repositorio
 |- data/      tablas, repositorios Exposed y datos semilla
 |- dto/       JSON de entrada y salida (mismos campos que la app)
 |- plugins/   serialización, errores en JSON y JWT
```
