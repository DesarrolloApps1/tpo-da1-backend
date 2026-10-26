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

Al arrancar crea las tablas y carga 5 comercios de ejemplo con sus premios. El `Dockerfile` es el que usa Render.

| Variable | Uso | Por defecto |
|---|---|---|
| `PORT` | Puerto de la API | `8080` |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexión a Postgres | Postgres local de `docker compose` |
| `JWT_SECRET` | Firma de los tokens de sesión. En Render tiene que ser un valor largo y secreto | `dev-secret` |
| `GOOGLE_CLIENT_ID` | Client ID **web** de Google Cloud, el mismo que la app pone en `GOOGLE_WEB_CLIENT_ID`. Es el `aud` que se exige en el ID token | vacío: se rechaza todo acceso con Google |

Los tests (`./gradlew build`) usan H2 en memoria en modo PostgreSQL, así que no necesitan Docker.

## Endpoints

| Endpoint | Uso | Estado |
|---|---|---|
| `POST /auth/google` | `{ idToken }`. Verifica el ID token de Google (firma, `iss`, `aud`, `exp`), crea o recupera el usuario y devuelve `{ token }`. 401 si el token no es válido | Listo |
| `POST /auth/email` | `{ email, password, register }`. Con `register: true` crea la cuenta (409 si el email existe); con `false` ingresa (401 si no coincide). 400 si el email no es válido o la contraseña tiene menos de 8 caracteres. Devuelve `{ token }` | Listo |
| `GET /rewards?since=` | Catálogo; con `since` (epoch millis) solo lo que cambió | Listo |
| `POST /redemptions` | Crea un canje con el UUID del teléfono. 201 nuevo, 200 repetido, 409 sin stock | TODO · US-03 (tpo-da1#5) |
| `GET /redemptions/{id}` | Estado de un canje del usuario | Listo |

Los dos endpoints de canjes exigen `Authorization: Bearer <token>`; sin token, con token vencido o mal firmado responden 401. Los errores siempre salen como `{ "error": "codigo" }`. Las contraseñas se guardan solo como hash bcrypt.

Los issues de todo el proyecto, backend incluido, están en `DesarrolloApps1/tpo-da1`. Cada tarea sale de `dev` en una rama `nombre/feature` y vuelve por PR a `dev` con el CI en verde.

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
