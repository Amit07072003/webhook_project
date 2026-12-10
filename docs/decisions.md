# Architectural Decisions

## 1. PostgreSQL + Transactional Outbox + Redis Streams (vs. Kafka or Direct Redis Publish)
- **Decision:** Keep PostgreSQL as the single source of truth and use Redis Streams with consumer groups as a fast, rebuildable transport queue via the Transactional Outbox pattern.
- **Why:** Writing directly to Redis before/after a DB commit risks lost jobs or phantom jobs on crash. The outbox guarantees eventual publication, while `RetryScheduler` can rebuild queue state from PostgreSQL if Redis restarts.

## 2. Atomic Conditional Update + `claim_token` (vs. In-Memory Locks)
- **Decision:** Workers claim deliveries via a single SQL `UPDATE deliveries SET status = 'PROCESSING', claim_token = ... WHERE ...` and must present the matching `claim_token` when persisting the attempt result.
- **Why:** Works across multiple worker instances, prevents duplicate concurrent delivery of the same attempt, and ensures a slow/stale worker whose lease expired cannot overwrite a newer worker's state.

## 3. At-Least-Once Delivery Semantics
- **Decision:** Target at-least-once delivery and include a stable `X-Event-Id` header and `event_id` JSON field.
- **Why:** HTTP requests cannot be enrolled in a distributed 2PC transaction with PostgreSQL; if a sender crashes after receiving a 200 OK but before persisting, a retry may re-deliver the event.

## 4. Soft Deletion of Endpoints
- **Decision:** `DELETE /api/v1/endpoints/{id}` marks `status = DELETED` and sets `deleted_at` rather than deleting the row.
- **Why:** Preserves foreign-key integrity and full delivery/attempt audit history. Pending deliveries targeting a deactivated/deleted endpoint are marked `CANCELLED` when claimed.

## 5. Atomic Lua Fixed-Window Rate Limiter
- **Decision:** Use a Redis Lua script (`INCR` + `PEXPIRE`) for both API rate limits and per-endpoint delivery throttling.
- **Why:** Shared state across multiple application instances with atomic TTL initialization. Endpoint throttling reschedules the delivery (`RETRY_SCHEDULED` + 1s) without incrementing `attempt_count`, avoiding wasted worker threads or false DLQ exhaustion.
