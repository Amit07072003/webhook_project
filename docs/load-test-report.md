# Load Test Report

## Test Environment
- **Date:** 2026-12-10
- **Machine / CPU / RAM:** Intel(R) Core(TM) i5-8250U CPU @ 1.60GHz (4 cores / 8 logical processors), 7.9 GB RAM (Windows)
- **Database & Queue:** PostgreSQL 16 (`localhost:5432`), Memurai 4.1.2 / Redis 7.2.5 compatible (`localhost:6379`)
- **Application Config:**
  - `WORKER_CONCURRENCY=10`
  - `OUTBOX_POLL_INTERVAL_MS=1000`, `OUTBOX_BATCH_SIZE=50`
  - `RATE_LIMIT_EVENTS_PER_SECOND=100`
  - Endpoint `rateLimitPerSecond=1000`
- **Recipient Simulation:** Local Node.js HTTP server (`http://localhost:9000/webhooks/ok`) returning `200 OK` (simulated local recipient, not an external internet service).

## Test Execution
Executed 120 concurrent `POST /api/v1/events` requests using a 25-worker Node.js `fetch` script (`concurrency=25`, `totalJobs=120`), each fanning out to 1 subscribed endpoint (`120` delivery jobs).

## Measured Results
- **Events Ingested:** `120` (`201 Created`: `120`, `429`: `0`, other errors: `0`)
- **Total Ingestion Duration:** `17.48 s` (`17,483.9 ms`)
- **Ingestion Throughput:** `6.9 req/s`
- **Ingestion Latency:**
  - **p50:** `1,941.5 ms`
  - **p95:** `10,379.1 ms`
  - **p99:** `11,004.8 ms`
- **Delivery Outcomes (`GET /api/v1/endpoints/{id}/stats`):**
  - **Total Deliveries:** `120`
  - **Successful (`200 OK`):** `120` (`100%`)
  - **Failed / Dead-Letter / Pending:** `0`
  - **Average Outbound Delivery Latency:** `131.42 ms`

## Observations & Bottlenecks
- All 120 deliveries completed with `0` lost jobs and `0` duplicate/failed deliveries.
- On this 4-core / 7.9 GB laptop running PostgreSQL, Memurai, Spring Boot, and 25 concurrent client workers simultaneously, ingestion p95/p99 latency rose to ~10–11s due to local CPU and HikariCP/PostgreSQL connection contention during simultaneous outbox polling and worker DB updates.
