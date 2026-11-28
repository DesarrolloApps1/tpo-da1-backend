# Take a Break · Backend

API REST de Take a Break en Ktor con PostgreSQL. Sirve el catálogo de comercios y premios, lleva el libro de puntos de cada usuario y registra los canjes. Las pausas y sus horarios nunca llegan al servidor: solo el total de puntos de cada día.

## Cómo correrlo

```bash
docker compose up -d --build   # API + Postgres
```

La API queda en http://localhost:8080. El emulador de Android la alcanza en http://10.0.2.2:8080 (el firewall de Windows bloquea al emulador contra procesos de la JVM del host, pero no contra puertos publicados por Docker). Si el 8080 está ocupado: `PORT=8081 docker compose up -d --build`. Para apagar: `docker compose down`.

Para desarrollar sin reconstruir la imagen, levantá solo Postgres y corré la API con Gradle:

```bash
docker compose up -d db   # Postgres local en el 5432
./gradlew run             # API en http://localhost:8080
```

Si el 5432 ya está ocupado:

```bash
DB_PORT=5433 docker compose up -d db
DB_URL=jdbc:postgresql://localhost:5433/takeabreak ./gradlew run
```

Al arrancar crea las tablas y sincroniza 6 comercios de ejemplo con sus premios (`data/Seed.kt`). El seed es idempotente: agrega lo que falta, actualiza lo que cambió y da de baja los premios que se sacaron de la lista, así que editarlo y volver a desplegar es la forma de cambiar el catálogo.

| Variable | Uso | Por defecto |
|---|---|---|
| `PORT` | Puerto de la API | `8080` |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexión a Postgres. `DB_URL` acepta JDBC o el formato `postgresql://usuario:clave@host/base` que da Render (opcional) | Postgres local de `docker compose` |
| `JWT_SECRET` | Firma de los tokens de sesión. Si se despliega en Render tiene que ser un valor largo y secreto | `dev-secret` |
| `GOOGLE_CLIENT_ID` | Client ID **web** de Google Cloud, el mismo que la app pone en `GOOGLE_WEB_CLIENT_ID`. Es el `aud` que se exige en el ID token | vacío: se rechaza todo acceso con Google |

Los tests (`./gradlew build`) usan H2 en memoria en modo PostgreSQL, así que no necesitan Docker.

## Endpoints

| Endpoint | Uso | Estado |
|---|---|---|
| `POST /auth/google` | `{ idToken }`. Verifica el ID token de Google (firma, `iss`, `aud`, `exp`), crea o recupera el usuario y devuelve `{ token }`. 401 si el token no es válido | Listo |
| `POST /auth/email` | `{ email, password, register }`. Con `register: true` crea la cuenta (409 si el email existe); con `false` ingresa (401 si no coincide). 400 si el email no es válido o la contraseña tiene menos de 8 caracteres. Devuelve `{ token }` | Listo |
| `GET /rewards?since=` | Catálogo; con `since` (epoch millis) solo lo que cambió | Listo |
| `POST /points/daily` | Recibe `[{ day, points }]` y devuelve `{ balance }`, el saldo que se puede gastar. 400 si los puntos no están entre 0 y 240 o el día es futuro o tiene más de 10 días | Listo |
| `POST /redemptions` | Crea un canje con el UUID del teléfono y descuenta el saldo. 201 nuevo, 200 repetido, 409 sin stock, 422 sin saldo, 404 premio inexistente o dado de baja | Listo |
| `POST /redemptions/{id}/use` | `{ pin }` del comercio. Pasa el canje a `USED`. 403 PIN incorrecto, 409 ya usado, vencido o rechazado, 404 si no existe o es de otro usuario | Listo |
| `GET /redemptions/{id}` | Estado de un canje del usuario (`ACTIVE`, `USED`, `EXPIRED`, `REJECTED`). 404 si no existe o es de otro usuario | Listo |

Los endpoints de puntos y de canjes exigen `Authorization: Bearer <token>`; sin token, con token vencido o mal firmado responden 401. Los errores siempre salen como `{ "error": "codigo" }`. Las contraseñas se guardan solo como hash bcrypt.

### Ejemplos

```http
GET /rewards?since=1767225600000
```

```json
{
  "businesses": [{ "id": "b1", "name": "Café Pausa", "address": "Gorriti 4800", "neighborhood": "Palermo",
                   "lat": -34.5889, "lng": -58.4306, "openingHours": "L a V 8 a 20 h", "category": "COFFEE" }],
  "rewards": [
    { "id": "b1-r1", "businessId": "b1", "title": "Café chico", "points": 60, "dailyStock": 20, "updatedAt": 1767225700000, "deleted": false },
    { "id": "b1-r3", "businessId": "b1", "title": "Brownie", "points": 90, "dailyStock": 8, "updatedAt": 1767225700000, "deleted": true }
  ]
}
```

`category` es el tipo de comercio (`COFFEE`, `BOOKS`, `ICE_CREAM`, `WELLNESS`, `BAKERY`, `GROCERY` u `OTHER`); la app lo usa para el ícono y los filtros de Explorar. Si un comercio cambia de categoría, sus premios se vuelven a publicar con un `updatedAt` nuevo para que el catálogo incremental la lleve.

Sin `since` devuelve todo el catálogo vigente. Con `since` devuelve solo los premios con `updatedAt` posterior, **incluidos los dados de baja** (`deleted: true`) para que la app los borre.

```http
POST /redemptions
Authorization: Bearer <token>

{ "id": "5f0c2a8e-3b1d-4c7a-9a51-0e6f2d1c9b77", "rewardId": "b1-r1", "points": 60 }
```

```json
201 Created
{ "id": "5f0c2a8e-...", "rewardId": "b1-r1", "points": 60, "code": "K7QM2X",
  "status": "ACTIVE", "createdAt": 1767225700000, "expiresAt": 1767226300000 }
```

- **Idempotente:** el `id` lo genera el teléfono. Si llega dos veces responde `200` con el mismo canje y el stock se descuenta una sola vez.
- **Stock:** cada premio tiene `dailyStock` canjes por día (se repone a la medianoche de Buenos Aires). El premio se bloquea (`SELECT ... FOR UPDATE`) mientras se cuenta y se guarda, así que dos canjes simultáneos del último stock dan uno `201` y otro `409 { "error": "out_of_stock" }`. Un canje rechazado sigue contando para el stock del día: si no, se podrían probar PINs sin límite creando canjes nuevos.
- **Saldo:** también se bloquea el usuario y el débito se guarda en la misma transacción que el canje, así que dos canjes simultáneos no gastan el mismo saldo: uno da `201` y el otro `422 { "error": "insufficient_balance" }`.
- **Puntos:** salen del premio en el servidor, no del pedido. La respuesta trae los que se cobraron.
- **Código:** 6 caracteres sin los que se confunden al dictarlos (0/O, 1/I/L). Vence a los 10 minutos: al consultarlo después figura `EXPIRED` y los puntos vuelven al saldo. También vuelven aunque nadie consulte ese canje, porque se revisan los vencidos antes de calcular el saldo.
- Si el `id` ya lo usó otro usuario responde `409 { "error": "id_taken" }`.

### Libro de puntos

```http
POST /points/daily
Authorization: Bearer <token>

[{ "day": "2026-11-08", "points": 120 }, { "day": "2026-11-07", "points": 45 }]
```

```json
200 OK
{ "balance": 165 }
```

- El saldo es la suma de los movimientos del usuario (créditos, débitos y devoluciones) y no se guarda aparte.
- Si el día ya existe se queda con el mayor valor, así que un reintento no suma dos veces.
- Si un día del envío no es válido se rechaza todo el envío (`400`, `invalid_points` o `invalid_day`).
- Una lista vacía no cambia nada y sirve para consultar el saldo.
- Límite conocido: una app modificada puede informar como máximo 240 puntos por día.

### Confirmar la entrega

El comercio escribe su PIN en el teléfono del cliente; no necesita una app propia.

```http
POST /redemptions/5f0c2a8e-.../use
Authorization: Bearer <token>

{ "pin": "4821" }
```

| Respuesta | Cuándo |
|---|---|
| `200` con el canje en `USED` | PIN correcto y canje vigente |
| `403 { "error": "wrong_pin", "attemptsLeft": 4 }` | PIN incorrecto. Es 403 y no 401 porque el 401 cierra la sesión en la app |
| `409 { "error": "rejected" }` | Quinto PIN incorrecto: el canje queda `REJECTED` y los puntos vuelven al saldo |
| `409 { "error": "already_used" }` | El código ya se usó |
| `409 { "error": "expired" }` | Pasaron los 10 minutos. Los puntos ya volvieron al saldo |

El paso a `USED` es un único `UPDATE ... WHERE status = 'ACTIVE'`, así que aunque lleguen dos pedidos juntos solo uno lo usa.

PINs de los comercios de ejemplo, guardados con hash bcrypt (solo sirven para la demo):

| Comercio | PIN |
|---|---|
| Café Pausa | 4821 |
| Librería Hoja | 7306 |
| Heladería Fría | 1954 |
| Yoga Calma | 6238 |
| Panadería Miga | 3075 |
| Verdulería Brote | 8142 |

## Despliegue en Render (opcional, último paso)

La demo corre con `docker compose`; Render solo hace falta si se quiere la API publicada. `render.yaml` es un Blueprint que crea la API (con el `Dockerfile`) y un Postgres administrado:

1. En Render: **New → Blueprint** y elegir este repo.
2. `DB_URL` se conecta sola a la base y `JWT_SECRET` se genera al azar. Completar `GOOGLE_CLIENT_ID` en el panel.
3. La API queda en `https://takeabreak-api.onrender.com`. En la app solo hay que cambiar `BASE_URL`.

En el plan gratis la API se duerme tras 15 minutos sin uso y la primera llamada tarda unos segundos.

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
