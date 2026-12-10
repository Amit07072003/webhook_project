# Architecture Overview

## Core Principles
1. **PostgreSQL is the source of truth:** Events, deliveries, delivery attempts, and outbox rows are persisted in PostgreSQL.
2. **Transactional Outbox:** `EventService.ingest` saves the `Event`, `Delivery` rows (`PENDING`), and `OutboxEvent` rows in a single PostgreSQL transaction.
3. **Redis Streams as transport:** `OutboxPublisher` polls unpublished outbox rows, publishes minimal job references (`deliveryId`, `jobType`) to the `webhook:deliveries` Redis Stream, and marks `published_at` only after Redis confirms the write. If Redis is unavailable, `OutboxPublisher` backs off exponentially (`5s`–`300s`) without losing database records, and `OutboxHealthIndicator` reports `DELAYED` on `/actuator/health`.
4. **Atomic Claim & Short Transactions:** `DeliveryWorker` reads from Redis consumer group `webhook-workers` using a bounded `ThreadPoolExecutor`:
   - Claims the delivery atomically in PostgreSQL (`claimDelivery` with `claim_token` and `locked_until` lease).
   - Executes the outbound HTTP POST **outside** any database transaction, with SSRF re-validation, `Redirect.NEVER`, connect/request timeouts, and discarded response bodies.
   - Persists `DeliveryAttempt` and transitions `Delivery` (`SUCCESS`, `RETRY_SCHEDULED`, `DEAD_LETTER`, or `FAILED`) only if `claim_token` still matches.
   - Sends `XACK` to Redis only after PostgreSQL persistence succeeds.
5. **Retry Scheduler & Lease Recovery:** `RetryScheduler` periodically scans PostgreSQL for due `RETRY_SCHEDULED` deliveries, expired `PROCESSING` leases, and stale `PENDING` rows, re-enqueuing them to Redis Streams.
6. **Distributed Rate Limiting:** `RedisRateLimiter` uses an atomic Redis Lua script (`INCR` + `PEXPIRE`):
   - `ApiRateLimitFilter` enforces per-user ingestion limits (`POST /api/v1/events`) and per-IP auth limits (`POST /api/v1/auth/login`, `/register`), returning `429 Too Many Requests` with `Retry-After`.
   - `DeliveryWorker` enforces per-endpoint `rate_limit_per_second`, rescheduling throttled deliveries (`RETRY_SCHEDULED` + 1s) without burning retry attempts or blocking worker threads.
