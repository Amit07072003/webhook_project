# Interview Presentation & Q&A Guide: Webhook Delivery & Monitoring Platform

## 1. 30-Second Elevator Pitch
> "I built a **Real-Time Webhook Delivery & Monitoring Platform** using **Spring Boot, PostgreSQL, Redis Streams, and React**. When a customer app sends an event, the platform validates and persists it in PostgreSQL using the **Transactional Outbox** pattern, fans out delivery jobs to subscribed webhook endpoints via **Redis Streams consumer groups**, and delivers them asynchronously with bounded worker pools, **database-level lease claiming (`claim_token`)**, **exponential backoff with jitter**, **Dead Letter Queue (DLQ)** + concurrency-safe **manual retry**, **distributed Redis Lua rate limiting**, and a **real-time React analytics dashboard**."

---

## 2. Tech Stack & Project Overview
| Layer | Technology |
|---|---|
| **Backend** | Java 17, Spring Boot 3.3.5, Spring Security + JWT (`jjwt`), Spring Data JPA, Flyway |
| **Database** | PostgreSQL 16 (source of truth; JSONB payloads; 4 Flyway migrations `V1`–`V4`) |
| **Queue & Rate Limiting** | Redis / Memurai (Redis Streams consumer groups + atomic Lua fixed-window rate limiter) |
| **Frontend** | React 18, Vite 5, custom API client with JWT + 401 redirect handling |
| **API Docs** | Springdoc OpenAPI 3.0 / Swagger UI with `bearerAuth` JWT support |
| **Testing** | Backend: JUnit 5 + Mockito + `@WebMvcTest` (**75 tests passing**); Frontend: Vitest + React Testing Library (**9 tests passing**); Live E2E & 120-job concurrency test |

### End-to-End Request & Delivery Flow
1. **Event Ingestion (`POST /api/v1/events`):**
   - `ApiRateLimitFilter` enforces per-user ingestion limits via Redis Lua (`429` if exceeded).
   - `EventService.ingest` checks tenant-scoped `Idempotency-Key` (`uk_events_user_idempotency` partial unique index).
   - In **one PostgreSQL transaction**, saves `Event`, one `Delivery` (`PENDING`) per `ACTIVE` subscribed endpoint (with `endpoint_url_snapshot`), and one `OutboxEvent`.
2. **Outbox Publication (`OutboxPublisher`):**
   - Polls unpublished outbox rows (`published_at IS NULL`), publishes minimal job data (`deliveryId`, `jobType`) to Redis Stream `webhook:deliveries`, and marks `published_at` **only after Redis confirms**.
   - Backs off exponentially (`5s`–`300s`) if Redis is unavailable and reports delay on `/actuator/health` (`OutboxHealthIndicator`).
3. **Async Worker Delivery (`DeliveryWorker` + `DeliveryService` + `WebhookHttpSender`):**
   - Reads from Redis consumer group `webhook-workers` using a bounded `ThreadPoolExecutor` (`concurrency=10`).
   - **Short TX 1 (`claimForProcessing`):** Atomically claims the delivery in PostgreSQL with `claim_token` and `locked_until` lease, increments `attempt_count`, and checks endpoint is still `ACTIVE`.
   - **Rate-Limit Check:** Checks `rl:endpoint:{endpointId}` in Redis; if exceeded, reschedules (`RETRY_SCHEDULED` + 1s) without burning an attempt or blocking the thread.
   - **HTTP POST (outside any DB transaction):** Re-validates URL/DNS for SSRF, enforces connect/request timeouts, uses `Redirect.NEVER`, discards response body, and sends `X-Event-Id` and `X-Event-Type`.
   - **Short TX 2 (`recordAttemptResult`):** Verifies `claim_token` still matches (rejecting stale workers), saves `DeliveryAttempt`, and transitions `Delivery` to `SUCCESS`, `RETRY_SCHEDULED`, `DEAD_LETTER`, or `FAILED`.
   - Sends `XACK` to Redis **only after** PostgreSQL commits.
4. **Retry & Recovery (`RetryScheduler`):**
   - Scans PostgreSQL for due `RETRY_SCHEDULED` jobs, expired `PROCESSING` leases, and stale `PENDING` rows, re-enqueuing them to Redis Streams.
5. **Monitoring & DLQ (`AnalyticsController`, `DeliveryController`, React UI):**
   - Real-time overview metrics, per-endpoint success rates, filtered/paginated deliveries, attempt timeline, and concurrency-safe manual retry (`POST /api/v1/deliveries/{id}/retry`).

### Verified Metrics (from Live Execution)
- **Automated Tests:** `75/75` backend tests + `9/9` frontend tests passing.
- **120-Job Concurrency Load Test** (`concurrency=25` against simulated local Node.js `200 OK` receiver on `localhost:9000` on 4-core i5-8250U, 7.9 GB RAM):
  - `120/120` ingested (`201 Created`) in `17.48 s` (`6.9 req/s`; `p50: 1,941.5 ms`, `p95: 10,379.1 ms`, `p99: 11,004.8 ms`).
  - `120/120` delivered (`SUCCESS`, `100%`, `0` lost/pending, average delivery latency `131.42 ms`).

---

## 3. Possible Interview Questions & Strong Answers

### A. Architecture & System Design

**Q1: Why did you use the Transactional Outbox pattern instead of writing directly to Redis after saving to PostgreSQL?**
> Writing to PostgreSQL and Redis in separate calls is a dual-write problem: if the app crashes after committing to PostgreSQL but before publishing to Redis, the delivery is silently lost; if it publishes to Redis before committing, a worker can read a `deliveryId` that doesn't exist yet (or never exists if the TX rolls back). With the Transactional Outbox, `Event`, `Delivery`, and `OutboxEvent` are committed atomically in PostgreSQL, and `OutboxPublisher` guarantees eventual publication to Redis.

**Q2: Why Redis Streams with consumer groups instead of Kafka or RabbitMQ?**
> Redis was already part of the stack for distributed rate limiting, and Redis Streams + consumer groups provide persistent stream entries, consumer group load balancing, and `XACK` acknowledgment without introducing ZooKeeper/KRaft/Kafka broker operational overhead for a modular monolith. Crucially, PostgreSQL—not Redis—is the source of truth, so `RetryScheduler` can rebuild queue state from PostgreSQL even if Redis restarts or loses data.

**Q3: What happens if Redis goes down?**
> Event ingestion (`POST /api/v1/events`) continues working normally because events, deliveries, and outbox rows are saved to PostgreSQL. `OutboxPublisher` catches the Redis failure, keeps `published_at = NULL`, increments `publish_attempts`, and backs off exponentially (`5s`–`300s`). `OutboxHealthIndicator` exposes `queueStatus: DELAYED` on `/actuator/health`. For API rate limiting (`RedisRateLimiter`), the filter fails open with a warning log so a Redis outage doesn't block event ingestion. When Redis recovers, `OutboxPublisher` and `RetryScheduler` drain the backlog.

**Q4: Do you guarantee exactly-once webhook delivery?**
> No—over HTTP, **exactly-once delivery is impossible** because an external HTTP call cannot participate in a 2-phase commit with PostgreSQL. If the recipient processes the `POST` and returns `200 OK`, but our worker crashes before committing `SUCCESS` to PostgreSQL, the lease expires and another worker retries. Therefore, the system guarantees **at-least-once delivery** and sends a stable `X-Event-Id` header and `event_id` JSON field so recipients can deduplicate idempotently.

---

### B. Concurrency, Locking & Worker Design

**Q5: How do you prevent two workers from delivering the same webhook simultaneously?**
> I don't rely on in-memory `synchronized` blocks or `HashMap` locks (which only work in a single JVM). Instead, `DeliveryRepository.claimDelivery` executes an **atomic conditional SQL `UPDATE`**:
> ```sql
> UPDATE deliveries
> SET status = 'PROCESSING', locked_by = :workerId, locked_until = :lockedUntil,
>     claim_token = :claimToken, attempt_count = attempt_count + 1
> WHERE id = :deliveryId
>   AND ((status IN ('PENDING', 'RETRY_SCHEDULED') AND next_attempt_at <= :now)
>        OR (status = 'PROCESSING' AND locked_until < :now))
> ```
> Only the worker whose `UPDATE` affects `1` row proceeds.

**Q6: Why do you have both `locked_until` (lease) and `claim_token`?**
> `locked_until` handles **crash recovery**: if a worker dies mid-HTTP call, its lease expires after `60s` so another worker can reclaim the job. `claim_token` handles **fencing / stale workers**: if Worker A pauses (e.g., long GC or slow socket) past its lease and Worker B reclaims the delivery with a new `claim_token`, when Worker A eventually finishes and calls `recordAttemptResult`, `findByIdAndClaimToken` returns empty, so Worker A cannot overwrite Worker B's state or create a conflicting attempt.

**Q7: Why do you keep database transactions short instead of wrapping the HTTP call in `@Transactional`?**
> Holding a PostgreSQL transaction open during an external HTTP call (which can take up to `10s` on timeout) exhausts HikariCP database connections and holds row locks, starving unrelated requests. Instead, `claimForProcessing` commits and releases the DB connection before `WebhookHttpSender.send()` runs, and `recordAttemptResult` opens a second short transaction afterward.

---

### C. Retries, Backoff, DLQ & Manual Retry

**Q8: Which failures do you retry, and which do you fail immediately?**
> `RetryPolicy` retries transient failures: connection/DNS errors, timeouts, HTTP `408`, HTTP `429` (respecting a valid integer `Retry-After` header clamped to `maxDelaySeconds = 300s`), and `5xx` responses. Other `4xx` responses (like `400` or `404`) are treated as permanent client/configuration errors and immediately marked `FAILED` without wasting retries.

**Q9: How do you calculate retry delays, and why not `Thread.sleep()`?**
> `delay = min(initialDelay * 2^(attemptNumber - 1), maxDelay)` with `±20%` random jitter (`initialDelay = 5s`, `maxDelay = 300s`, `maxAttempts = 5`). Jitter prevents thundering-herd retries when many deliveries fail together. We never `Thread.sleep()` in a worker thread for backoff; instead we persist `next_attempt_at` in PostgreSQL, `XACK` the current Redis message, and let `RetryScheduler` re-enqueue it when due.

**Q10: How is manual retry in the DLQ protected against double-clicks or concurrent operators?**
> `DeliveryService.manualRetry` checks ownership and that the endpoint is `ACTIVE`, then runs an atomic conditional `UPDATE` (`triggerManualRetry`) requiring `status IN ('DEAD_LETTER', 'FAILED')`, recording `manual_retry_by` and `manual_retry_at`. If two users click retry simultaneously, the first updates `1` row and writes a new `OutboxEvent`; the second updates `0` rows and receives `409 Conflict` (`DuplicateResourceException`). Prior `delivery_attempts` rows are never erased—the new attempt continues the sequence (`TriggerType.MANUAL`).

---

### D. Security, SSRF & Rate Limiting

**Q11: How do you prevent SSRF (Server-Side Request Forgery) on user-configured webhook URLs?**
> 1. `WebhookUrlValidator` enforces `https://` in production (only allowing `http://localhost` when `APP_ENV=local`), rejects userinfo (`user:pass@`), and blocks cloud metadata hostnames (`169.254.169.254`, `metadata.google.internal`).
> 2. It resolves DNS (`InetAddress.getAllByName`) and rejects loopback, site-local/private, link-local, any-local, and multicast IPs.
> 3. `WebhookHttpSender` **re-validates at send time** (mitigating DNS rebinding) and configures `HttpClient` with `Redirect.NEVER` so a `302` redirect cannot bypass validation.

**Q12: How do you enforce multi-tenant isolation?**
> Every `WebhookEndpoint` and `Event` stores `user_id` from the authenticated JWT (`AuthenticatedUser.userId()`), never from request bodies. All repository queries filter by `userId` (joining `Delivery` -> `Event` on `e.userId = :userId`) and return `404 Not Found` when a user accesses another user's ID, avoiding existence leakage.

**Q13: How does your rate limiter work across multiple backend instances?**
> `RedisRateLimiter` runs an atomic Redis Lua script (`INCR` + `PEXPIRE` when `current == 1`) so counters are shared across all instances without race conditions on TTL initialization.
> - **API level (`ApiRateLimitFilter`):** Limits `POST /api/v1/events` per user (`100/s`) and `/api/v1/auth/login|register` per IP (`20/min`), returning `429 Too Many Requests` with `Retry-After`.
> - **Endpoint delivery level (`DeliveryWorker`):** Checks `rl:endpoint:{endpointId}` against `rate_limit_per_second`. If throttled, `rescheduleThrottled` decrements `attempt_count` back, sets `RETRY_SCHEDULED` for `+1s`, and `XACK`s the message—so throttling neither blocks worker threads nor burns retry attempts.

---

### E. Real Bugs You Diagnosed & Fixed (High-Signal Interview Story)

**Q14: Tell me about a tricky bug you hit and how you debugged it.**
> **Bug 1 (PostgreSQL + Hibernate 6 untyped `null` parameters):** In live testing, `GET /api/v1/deliveries` and `/dead-letter` returned `500` when optional filters (`eventType`, `from`, `to`) were `null`, because PostgreSQL JDBC cannot infer types for `(:from IS NULL OR d.createdAt >= :from)`. I replaced the static JPQL query with a dynamic JPA `CriteriaBuilder` implementation (`DeliveryRepositoryImpl`) that only adds predicates for non-null filters.
>
> **Bug 2 (`DeliveryWorker` stalled on `BUSYGROUP`):** Deliveries stayed `PENDING` with `lag > 0` in Redis. Inspecting logs showed `createGroup` threw `RedisSystemException("Error in execution")` wrapping `RedisBusyException: BUSYGROUP ...` in `getCause()`. Checking only the outer `ex.getMessage()` missed `"BUSYGROUP"`. I fixed `ensureConsumerGroup()` to walk the exception cause chain and switched `XREADGROUP` to non-blocking polling so it never blocks Lettuce's shared native connection.

---

### F. Trade-Offs & Future Improvements
- **Fixed-window vs. Sliding-window rate limiting:** The Lua `INCR`/`PEXPIRE` fixed window is fast and atomic, though a burst at a window boundary can allow up to 2x momentarily; upgrading to a Redis sorted-set sliding window or token bucket is a localized change in `RedisRateLimiter`.
- **HMAC Webhook Signing:** The `webhook_endpoints` table already includes `signing_secret_encrypted` for future HMAC-SHA256 `X-Signature` headers.
- **Load-test bottleneck:** At 25 concurrent clients on a 4-core laptop, ingestion `p95` reached `10.38s` due to local CPU and HikariCP contention between ingestion and worker updates; in production, separating the API and worker processes (`APP_WORKER_ENABLED=false` on API nodes) and sizing HikariCP + PostgreSQL separately eliminates that contention.
