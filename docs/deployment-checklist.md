# Deployment Readiness Checklist

## 1. Required Production Environment Variables
Never commit real secrets. Set these environment variables in your target runtime:

| Variable | Example / Production Value | Notes |
|---|---|---|
| `APP_ENV` | `production` | Disables `http://localhost` webhook URLs and enforces HTTPS + SSRF IP blocking |
| `JWT_SECRET` | 32+ char random secret | Required; startup fails if missing |
| `POSTGRES_HOST` / `POSTGRES_PORT` / `POSTGRES_DB` | `<db-host>` / `5432` / `webhook_platform` | PostgreSQL 16+ |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` | `<db-user>` / `<strong-password>` | Must have schema/table privileges for Flyway |
| `REDIS_HOST` / `REDIS_PORT` | `<redis-host>` / `6379` | Redis 7+ (or Memurai) |
| `CORS_ALLOWED_ORIGINS` | `https://app.yourdomain.com` | Comma-separated frontend origins |
| `VITE_API_BASE_URL` | `https://api.yourdomain.com` | Set at frontend build time (`npm run build`) |

Optional tuning:
- `APP_WORKER_ENABLED=true|false` and `APP_SCHEDULING_ENABLED=true|false` (to separate API nodes from worker nodes).
- `WORKER_CONCURRENCY=10`, `RATE_LIMIT_EVENTS_PER_SECOND=100`, `RATE_LIMIT_AUTH_PER_MINUTE=20`.

## 2. Security & Reliability Pre-Flight Checks
- [x] `spring.jpa.hibernate.ddl-auto=validate` (no auto-DDL in production; Flyway `V1`–`V4` manages schema).
- [x] `APP_ENV=production` enforces HTTPS-only webhook destinations, DNS revalidation before HTTP send, `Redirect.NEVER`, and 10s request timeout.
- [x] `.gitignore` excludes `.env`, `.env.local`, `backend/target/`, `frontend/node_modules/`, `frontend/dist/`.
- [x] `CORS_ALLOWED_ORIGINS` externalized from `SecurityConfig`.
- [x] Health & probes enabled on `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` (including PostgreSQL, Redis, and `OutboxHealthIndicator`).

## 3. Build & Run Artifacts
### Backend Fat JAR
```powershell
cd backend
mvn clean package
java -jar target/webhook-platform-0.1.0-SNAPSHOT.jar
```

### Frontend Static Bundle
```powershell
cd frontend
$env:VITE_API_BASE_URL = "https://api.yourdomain.com"
npm ci
npm test
npm run build
# Serve frontend/dist/ via Nginx, Caddy, S3/CloudFront, or static host
```
