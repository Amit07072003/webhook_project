# Real-Time Webhook Delivery & Monitoring Platform

A reliable, multi-tenant webhook delivery and monitoring platform built with **Spring Boot**, **PostgreSQL**, **Redis Streams**, and **React**.

## Prerequisites & Versions
- **Java:** 17 (verified with OpenJDK `17.0.20`)
- **Maven:** 3.9.9 (or `mvn` on PATH)
- **Node.js & npm:** Node `v24.19.0`, npm `11.17.0`
- **PostgreSQL:** 16 (`docker-compose.yml`)
- **Redis:** 7 (`docker-compose.yml`)

## 1. Environment Setup (Windows PowerShell)
Copy `.env.example` to `.env` and set a secure `JWT_SECRET` (at least 32 characters):
```powershell
Copy-Item .env.example .env
```

## 2. Start PostgreSQL and Redis
```powershell
docker compose up -d
```
Verify both containers are healthy:
```powershell
docker compose ps
```

## 3. Database Migrations
Flyway migrations (`backend/src/main/resources/db/migration/V1__init.sql` through `V4__create_events_deliveries_attempts_outbox.sql`) run automatically when the Spring Boot backend starts.

## 4. Start the Backend (API + Outbox Publisher + Delivery Worker)
Load `.env` into your PowerShell session and start Spring Boot:
```powershell
Get-Content .env | Where-Object { $_ -and -not $_.StartsWith('#') } | ForEach-Object {
    $parts = $_ -split '=', 2
    [Environment]::SetEnvironmentVariable($parts[0], $parts[1], 'Process')
}
cd backend
mvn spring-boot:run
```
> **Note:** If `mvn` is not on your `PATH`, use `& "$env:USERPROFILE\.m2\apache-maven-3.9.9\bin\mvn.cmd" spring-boot:run`.

To run a dedicated worker-only or API-only process, toggle `APP_WORKER_ENABLED` (`true`/`false`) and `APP_SCHEDULING_ENABLED` (`true`/`false`).

## 5. Start the Frontend
```powershell
cd frontend
npm install
npm run dev
```
Open `http://localhost:5173`.

## 6. Swagger UI & Health
- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`
- **Health (includes `outbox` queue delay status):** `http://localhost:8080/actuator/health`

## 7. Run Automated Tests
### Backend (JUnit 5 + Mockito + Spring WebMvcTest)
```powershell
cd backend
mvn test
```
### Frontend (Vitest + React Testing Library)
```powershell
cd frontend
npm test
```

## 8. Documentation
- [Architecture Overview](docs/architecture.md)
- [ER Diagram (Mermaid)](docs/er-diagram.mmd)
- [Architecture Decisions](docs/decisions.md)
- [API Testing & Recipient Simulation Guide](docs/api-testing.md)
- [Load Test Guide & Report](docs/load-test-report.md)
