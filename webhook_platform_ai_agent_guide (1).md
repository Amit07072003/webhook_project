# AI Agent Project Brief: Real-Time Webhook Delivery & Monitoring Platform

> **Purpose:** Give this document to an AI coding agent as the project
> specification and working rules. The agent must build the application
> incrementally, explain its decisions, keep code small and readable,
> and avoid inventing unfinished functionality.

------------------------------------------------------------------------

## 1. Project objective

Build a reliable webhook delivery and monitoring platform for developers
and businesses.

A customer application sends an event to this platform, for example
`order.created`. The platform validates and stores the event, finds all
active webhook endpoints subscribed to that event type, creates one
delivery record per matching endpoint, and delivers each record
asynchronously.

The platform must remain reliable when recipient servers are slow,
unavailable, or return errors. It must support retries, exponential
backoff, delivery history, a Dead Letter Queue (DLQ), manual retry,
monitoring, and recovery after application or Redis failures.

### Example incoming event

``` json
{
  "event_type": "order.created",
  "source": "ecommerce",
  "payload": {
    "order_id": "ORD1024",
    "amount": 2500
  }
}
```

### Example outgoing webhook request

``` http
POST https://customer.example.com/webhooks/orders
Content-Type: application/json
X-Event-Id: evt_1001
X-Event-Type: order.created
```

``` json
{
  "event_id": "evt_1001",
  "event_type": "order.created",
  "source": "ecommerce",
  "payload": {
    "order_id": "ORD1024",
    "amount": 2500
  },
  "created_at": "2026-12-10T10:30:00Z"
}
```

The recipient's successful HTTP response should be treated as a
successful delivery according to the configured success policy (normally
any `2xx` response).

------------------------------------------------------------------------

## 2. Fixed technology choices

Use this stack unless the project owner explicitly changes it:

  Layer                  Technology
  ---------------------- -----------------------------------------
  Frontend               React.js
  Backend                Java + Spring Boot
  Database               PostgreSQL
  Queue and scheduling   Redis Streams (consumer groups)
  Authentication         Spring Security + JWT
  API documentation      Springdoc OpenAPI / Swagger UI
  Backend tests          JUnit 5 + Mockito
  Frontend tests         React Testing Library (where practical)
  API testing            Postman
  Build                  Maven
  Local environment      Docker Compose for PostgreSQL and Redis

Use compatible, stable versions. Do not blindly choose the newest
version or change versions during implementation without explaining why.

### Important Redis design choice

Use **Redis Streams with consumer groups** for the initial
implementation. Do not describe Redis as a durable database. PostgreSQL
is the source of truth. Redis is a processing/transport mechanism that
can be rebuilt from persisted database state.

Do not introduce Kafka, RabbitMQ, Kubernetes, microservices, cloud
services, or extra infrastructure unless the project owner asks for
them. Keep the first version a modular monolith with a separately
running background worker process/profile if needed.

------------------------------------------------------------------------

## 3. Required product features

### 3.1 User account and authentication

-   Register a developer account.
-   Log in and receive a JWT.
-   Protect private dashboard and management APIs.
-   Associate every endpoint and event with its owner/tenant.
-   Never return another user's private endpoint configuration or
    delivery data.
-   Store passwords using a strong password encoder such as BCrypt.
-   Never store plaintext passwords or JWT signing secrets in source
    code.

### 3.2 Webhook endpoint management

A logged-in developer can:

-   Create an endpoint with a destination URL and display name.
-   Update its URL, enabled/disabled state, and configuration.
-   Delete or deactivate an endpoint.
-   Subscribe/unsubscribe to event types.
-   View endpoint delivery statistics.
-   Set an endpoint-level rate limit.

Validation rules:

-   Only allow `https` URLs in production. For local development, allow
    `http://localhost` explicitly.
-   Reject malformed URLs and unsupported schemes.
-   Protect against SSRF: do not allow loopback, private-network,
    link-local, or cloud metadata addresses in production. Revalidate
    DNS/IP at connection time where feasible and do not trust a URL
    merely because it passed string validation.
-   Do not expose endpoint secrets after creation. Show a masked value
    if a signing secret is added.
-   Prefer soft deletion/deactivation so pending delivery history is not
    destroyed.

### 3.3 Event ingestion

Create an authenticated API that accepts events.

Example:

``` http
POST /api/v1/events
Authorization: Bearer <JWT>
Idempotency-Key: order-ORD1024
Content-Type: application/json
```

Requirements:

1.  Validate required fields: `event_type`, `source`, and `payload`.
2.  Generate a unique event ID on the server.
3.  Store the event in PostgreSQL before acknowledging it.
4.  Check the idempotency key within the correct user/tenant scope.
5.  If the same key is submitted again, return the original event/result
    rather than creating another event.
6.  Find all active endpoints subscribed to the event type.
7.  Create one delivery row for each matching endpoint.
8.  Persist corresponding outbox records in the same database
    transaction.
9.  Return promptly; do not wait for external webhook requests to
    finish.

Use a unique database constraint for idempotency, not only an in-memory
check.

### 3.4 Asynchronous delivery

A background worker should:

1.  Read eligible delivery jobs from Redis Streams.
2.  Claim/process jobs using a consumer group.
3.  Atomically claim a delivery in PostgreSQL before sending it.
4.  Send an HTTP POST to the configured endpoint.
5.  Enforce a configurable connection/read/overall timeout.
6.  Record HTTP status, response time, attempt number, and a safe error
    summary.
7.  Mark successful deliveries as `SUCCESS`.
8.  Schedule retryable failures for a later time.
9.  Move exhausted deliveries to `DEAD_LETTER`.
10. Acknowledge the Redis Stream message only after the durable database
    state is safely updated.

A slow endpoint must not block unrelated deliveries. Use a bounded
worker pool and per-request timeouts. Do not create an unbounded number
of threads or HTTP requests.

### 3.5 Retry policy

Make retry policy configurable, with sensible defaults. Initial example:

-   Maximum attempts: 5 total attempts (confirm whether the first
    request counts as attempt 1 and use that definition consistently).
-   Initial delay: 5 seconds.
-   Exponential multiplier: 2.
-   Maximum delay: 5 minutes.
-   Add random jitter to avoid many jobs retrying at exactly the same
    time.

Formula before applying the maximum and jitter:

``` text
delay = min(initialDelay * 2^(attemptNumber - 1), maximumDelay)
```

Retry likely transient failures, such as:

-   Connection failures.
-   Timeouts.
-   HTTP `408`.
-   HTTP `429` (respect `Retry-After` when valid).
-   HTTP `5xx`.

Treat other `4xx` responses as non-retryable by default, except
explicitly configured cases. Document the policy.

Do not sleep inside a worker thread while waiting for a retry. Persist
`next_attempt_at` and let a scheduler/publisher enqueue the delivery
when it becomes due.

### 3.6 Dead Letter Queue and manual retry

-   A delivery that exhausts its retry policy becomes `DEAD_LETTER`.
-   Keep its event, endpoint reference/snapshot, attempt history, and
    failure reason.
-   Provide a paginated DLQ screen/API.
-   A manual retry action must create a safe new processing cycle for
    the existing delivery or a clearly linked retry generation.
-   Prevent two users/workers from triggering the same manual retry
    simultaneously.
-   Record who initiated the manual retry and when.
-   Do not erase prior attempt history.

### 3.7 Dashboard and analytics

Show:

-   Total events received.
-   Successful deliveries.
-   Failed/dead-letter deliveries.
-   Pending and processing deliveries.
-   Average response time.
-   Endpoint-wise success rate.
-   Recent failure logs.
-   Delivery attempts and timestamps.

All statistics must come from real persisted data. Do not use hardcoded
or fabricated chart values.

Support pagination, filtering by date/status/event type/endpoint,
sorting, loading states, empty states, and useful error messages.

------------------------------------------------------------------------

## 4. Core reliability rules

These are architectural requirements, not optional polish.

### 4.1 PostgreSQL is the source of truth

Persist events, deliveries, attempts, and outbox records in PostgreSQL.
Redis messages must contain identifiers or minimal job data, not the
only copy of an event.

### 4.2 Transactional Outbox pattern

Prevent the following failure:

1.  Event and delivery are saved in PostgreSQL.
2.  Application crashes before publishing the Redis job.
3.  The event remains stored but is never processed.

Solution:

-   In one PostgreSQL transaction, save the event, delivery rows, and
    outbox rows.
-   A separate publisher polls unpublished outbox rows.
-   Publish a job to Redis.
-   Mark the outbox row published only after Redis confirms the write.
-   If the publisher crashes after publishing but before marking the
    row, it may publish again. Therefore workers must be idempotent and
    duplicate jobs must be safe.
-   Run a recovery process that finds due, non-terminal deliveries that
    are not actively claimed and republishes them when needed.

Do not claim that the outbox makes Redis and PostgreSQL one atomic
transaction. It provides reliable eventual publication through retry and
idempotent processing.

### 4.3 Duplicate processing and concurrency

Use database-level concurrency control, not only a Java `synchronized`
block or an in-memory map.

Possible approach:

-   Add `status`, `locked_until`, `locked_by`, and/or a claim token to
    delivery rows.
-   Claim a job in a short transaction using an atomic conditional
    update or `SELECT ... FOR UPDATE SKIP LOCKED`.
-   Only the worker that successfully claims the delivery may proceed.
-   Use a lease/visibility timeout so a crashed worker's job can be
    reclaimed.
-   Ensure stale workers cannot overwrite a newer claim; use a claim
    token or version check.
-   Keep database transactions short. Do not hold a database lock while
    making an external HTTP request.

### 4.4 Delivery semantics

The system should target **at-least-once delivery**, not promise
exactly-once delivery over HTTP.

A recipient may receive a request even if the sender crashes before
recording the success response. Retrying may send the same event again.
Include a stable `event_id` and recommend that recipients deduplicate by
this ID.

### 4.5 Endpoint deletion while deliveries are pending

Define and document a consistent policy:

-   Prefer deactivation/soft deletion.
-   Do not erase existing event or delivery history.
-   Pending deliveries to a deactivated endpoint should be cancelled or
    retained according to a documented policy.
-   A delivery already in progress may finish; do not silently lose its
    history.
-   Do not send new events to inactive endpoints.

### 4.6 Redis unavailable

-   Do not discard database records if Redis is unavailable.
-   Keep outbox records unpublished and retry publication with backoff.
-   Expose health/metrics indicating queue publishing is delayed.
-   When Redis recovers, the publisher resumes.
-   Make sure duplicate republishing is harmless.

### 4.7 Rate limiting

Implement:

-   API-level rate limits for event ingestion and sensitive endpoints.
-   Endpoint-level delivery rate limits.
-   Shared rate-limit state when multiple application instances are
    running; do not rely on per-process counters.
-   Return HTTP `429` for API rate-limit violations.
-   For endpoint delivery throttling, reschedule the job instead of
    blocking a worker.

Use Redis atomic operations/Lua or another concurrency-safe mechanism
for distributed limits. Explain the chosen algorithm (token bucket or
sliding window).

------------------------------------------------------------------------

## 5. Suggested database model

Create migrations (Flyway or Liquibase; choose one and use it
consistently). Do not rely on automatic schema creation in production.

### `users`

-   `id` UUID primary key
-   `name`
-   `email` unique
-   `password_hash`
-   `created_at`
-   `updated_at`

### `webhook_endpoints`

-   `id` UUID primary key
-   `user_id` foreign key
-   `name`
-   `url`
-   `status` (`ACTIVE`, `INACTIVE`, `DELETED`)
-   `signing_secret_encrypted` nullable, if request signing is
    implemented
-   `rate_limit_per_second`
-   `created_at`
-   `updated_at`
-   `deleted_at` nullable

### `endpoint_subscriptions`

-   `id` UUID primary key
-   `endpoint_id` foreign key
-   `event_type`
-   Unique constraint on (`endpoint_id`, `event_type`)

### `events`

-   `id` UUID primary key
-   `user_id` foreign key
-   `event_type`
-   `source`
-   `payload` JSONB
-   `idempotency_key` nullable
-   `created_at`

Add a unique constraint on (`user_id`, `idempotency_key`) when the key
is not null. Confirm PostgreSQL's nullable unique behavior and use a
partial unique index if appropriate.

### `deliveries`

-   `id` UUID primary key
-   `event_id` foreign key
-   `endpoint_id` foreign key, nullable only if the deletion strategy
    requires it
-   `endpoint_url_snapshot` (preserve destination used for this
    delivery)
-   `status` (`PENDING`, `PROCESSING`, `RETRY_SCHEDULED`, `SUCCESS`,
    `FAILED`, `DEAD_LETTER`, `CANCELLED`)
-   `attempt_count`
-   `next_attempt_at`
-   `locked_by` nullable
-   `locked_until` nullable
-   `claim_token` nullable
-   `last_http_status` nullable
-   `last_error` nullable
-   `response_time_ms` nullable
-   `created_at`
-   `updated_at`

### `delivery_attempts`

-   `id` UUID primary key
-   `delivery_id` foreign key
-   `attempt_number`
-   `http_status` nullable
-   `response_time_ms` nullable
-   `error_type` nullable
-   `error_message` safe/truncated
-   `started_at`
-   `finished_at`
-   `trigger_type` (`AUTOMATIC`, `MANUAL`)

Unique constraint on (`delivery_id`, `attempt_number`) unless a
retry-generation model is selected.

### `outbox`

-   `id` UUID primary key
-   `delivery_id` foreign key
-   `job_type`
-   `available_at`
-   `published_at` nullable
-   `publish_attempts`
-   `last_error` nullable
-   `created_at`

Add indexes for common queries: delivery status + next attempt time,
event user + creation time, endpoint + status, outbox published state +
available time, and attempt delivery + attempt number.

### Data model notes

-   Use UUIDs consistently.
-   Use UTC timestamps (`Instant` in Java; `TIMESTAMPTZ` in PostgreSQL).
-   Use JSONB for flexible event payloads.
-   Use foreign keys and appropriate indexes.
-   Use database migrations.
-   Avoid storing full response bodies or secrets unnecessarily.
-   Define retention/cleanup policy without deleting audit history
    prematurely.

------------------------------------------------------------------------

## 6. Suggested backend package structure

Keep a modular monolith. Organize by feature rather than putting every
class into one large package.

``` text
backend/
  src/main/java/com/example/webhook/
    WebhookApplication.java
    config/
      SecurityConfig.java
      RedisConfig.java
      HttpClientConfig.java
    common/
      exception/
      response/
      validation/
    auth/
      AuthController.java
      AuthService.java
      JwtService.java
      dto/
    endpoint/
      EndpointController.java
      EndpointService.java
      EndpointRepository.java
      entity/
      dto/
    event/
      EventController.java
      EventService.java
      EventRepository.java
      entity/
      dto/
    delivery/
      DeliveryService.java
      DeliveryWorker.java
      DeliveryRepository.java
      RetryPolicy.java
      DeliveryAttemptRepository.java
      entity/
    outbox/
      OutboxPublisher.java
      OutboxRepository.java
      entity/
    analytics/
      AnalyticsController.java
      AnalyticsService.java
    rate_limit/
  src/main/resources/
    application.yml
    db/migration/
  src/test/java/
```

Use DTOs at API boundaries. Do not expose JPA entities directly from
controllers.

------------------------------------------------------------------------

## 7. Suggested frontend structure

``` text
frontend/
  src/
    app/ or pages/
    components/
      layout/
      common/
      dashboard/
      endpoints/
      events/
      deliveries/
      analytics/
    features/
      auth/
      endpoints/
      events/
      deliveries/
    services/
      apiClient.js
      authService.js
    hooks/
    utils/
    styles/
```

Frontend expectations:

-   Use a consistent, professional dashboard layout.
-   Keep components small and focused.
-   Keep API calls out of large UI components; use service
    modules/hooks.
-   Handle loading, success, empty, and error states.
-   Use server-side pagination for large event/delivery lists.
-   Protect authenticated routes.
-   Do not put JWTs or API secrets in source code.
-   Do not hardcode analytics or fake successful responses.
-   Confirm destructive actions.
-   Make forms validate input and display useful field-level errors.
-   Use accessible labels and keyboard-friendly controls.

------------------------------------------------------------------------

## 8. API outline

Use `/api/v1` as the API prefix. Exact DTO fields can be refined, but
keep naming consistent.

### Authentication

  Method   Path                      Purpose
  -------- ------------------------- ----------------
  POST     `/api/v1/auth/register`   Create account
  POST     `/api/v1/auth/login`      Authenticate
  GET      `/api/v1/auth/me`         Current user

### Endpoints

  Method   Path                                     Purpose
  -------- ---------------------------------------- ----------------------------
  POST     `/api/v1/endpoints`                      Create endpoint
  GET      `/api/v1/endpoints`                      List user's endpoints
  GET      `/api/v1/endpoints/{id}`                 Endpoint details
  PUT      `/api/v1/endpoints/{id}`                 Update endpoint
  DELETE   `/api/v1/endpoints/{id}`                 Deactivate/delete endpoint
  PUT      `/api/v1/endpoints/{id}/subscriptions`   Replace subscriptions
  GET      `/api/v1/endpoints/{id}/stats`           Endpoint statistics

### Events and deliveries

  Method   Path                               Purpose
  -------- ---------------------------------- ------------------------------
  POST     `/api/v1/events`                   Ingest event
  GET      `/api/v1/events`                   List events
  GET      `/api/v1/events/{id}`              Event detail
  GET      `/api/v1/deliveries`               List deliveries
  GET      `/api/v1/deliveries/{id}`          Delivery detail and attempts
  GET      `/api/v1/deliveries/dead-letter`   List DLQ deliveries
  POST     `/api/v1/deliveries/{id}/retry`    Manual retry

### Analytics and health

  Method   Path                            Purpose
  -------- ------------------------------- ------------------------
  GET      `/api/v1/analytics/overview`    Dashboard totals
  GET      `/api/v1/analytics/endpoints`   Endpoint success rates
  GET      `/actuator/health`              Application health

Always enforce ownership checks. A user must not access another user's
endpoint, event, delivery, or analytics by changing an ID.

------------------------------------------------------------------------

## 9. Code quality and implementation rules for the AI agent

These rules must be followed for every file.

### 9.1 Keep code small and understandable

-   Prefer small methods with one clear responsibility.
-   Keep controllers thin: validate/request mapping, call service,
    return response.
-   Put business logic in services.
-   Keep repository methods focused on data access.
-   Avoid giant classes, giant components, deeply nested conditions, and
    overly long methods.
-   Extract a helper only when it improves clarity; do not create
    unnecessary abstractions.
-   Use descriptive names such as `createDelivery`, `claimNextDelivery`,
    and `calculateRetryDelay`.
-   Avoid meaningless names such as `data1`, `temp`, `obj`, `abc`, or
    `handleStuff`.
-   Do not compress code into one-line expressions to reduce line count.
    Readability is more important than fewer lines.
-   Avoid unnecessary design patterns, interfaces, wrappers, factories,
    and layers for a small feature.
-   Do not duplicate business logic across controllers.

### 9.2 Comments must explain code flow

Add short, useful comments where they clarify **why** something happens
or explain a non-obvious step.

Good example:

``` java
// Save the event and outbox row together so a crash cannot lose the publish request.
@Transactional
public EventResponse ingest(CreateEventRequest request, UUID userId) {
    // 1. Check idempotency before creating a new event.
    // 2. Save the event.
    // 3. Create matching delivery and outbox records.
    // 4. Return without waiting for webhook HTTP calls.
}
```

Comment guidelines:

-   Explain important flow steps, retry decisions, locking,
    transactions, and recovery behavior.
-   Explain non-obvious business rules.
-   Keep comments accurate when code changes.
-   Do not add comments that merely repeat the next line.
-   Do not write a comment for every variable or obvious statement.
-   Add class-level comments for complex workers/publishers explaining
    their responsibility and lifecycle.
-   Include a short flow comment at the start of complex methods.

### 9.3 Correctness and safety

-   Validate all external input on the backend, even if the frontend
    validates it.
-   Use parameterized database access/JPA; never concatenate user input
    into SQL.
-   Never log passwords, JWTs, API keys, signing secrets, or full
    sensitive payloads.
-   Do not expose stack traces or internal exception details to API
    clients.
-   Use centralized exception handling with consistent error responses.
-   Use secure password hashing.
-   Use authorization and ownership checks on every user-owned resource.
-   Avoid SSRF when making outbound requests to user-configured URLs.
-   Restrict outbound HTTP protocols and validate resolved destination
    IPs.
-   Set HTTP timeouts; never make unbounded external calls.
-   Limit response body size and sanitize error messages before
    storing/logging them.
-   Do not trust client-provided event IDs, user IDs, delivery status,
    attempt count, or ownership.
-   Do not use `Thread.sleep()` for retry scheduling.
-   Do not hold a database transaction/row lock open during a network
    call.
-   Do not use in-memory state as the only protection against duplicate
    work.
-   Do not use `@Async` as a replacement for a durable queue.
-   Do not claim exactly-once HTTP delivery.

### 9.4 Database and transaction rules

-   Use migrations for schema changes.
-   Add database constraints for uniqueness and relationships.
-   Use transactions around event + delivery + outbox creation.
-   Keep transactions short.
-   Use optimistic or pessimistic locking intentionally and explain the
    choice.
-   Ensure retry scheduling is persisted before acknowledging the
    current queue message.
-   Store every delivery attempt as a separate row.
-   Preserve historical attempts after manual retry.
-   Use UTC timestamps.
-   Avoid N+1 query patterns in list/statistics APIs.
-   Add pagination and indexes for frequently queried fields.

### 9.5 Redis and worker rules

-   Redis is not the source of truth; PostgreSQL is.
-   Make job processing idempotent.
-   Use consumer groups and pending-message recovery.
-   Acknowledge a stream message only after durable processing state is
    saved.
-   Recover messages left pending by crashed consumers.
-   Use bounded concurrency and endpoint-level throttling.
-   Use leases/claim tokens so crashed workers can be recovered and
    stale workers cannot overwrite newer work.
-   Ensure a duplicate Redis message cannot create duplicate delivery
    attempts for the same active attempt.
-   Keep retry jobs scheduled by time; do not block worker threads
    waiting for delay.
-   Provide a recovery/reconciliation process for due deliveries and
    unpublished outbox rows.

### 9.6 Frontend rules

-   Use reusable components, but do not over-engineer.
-   Use a shared API client for base URL, authentication headers, and
    common error handling.
-   Do not store secrets in frontend source code.
-   Avoid calling APIs repeatedly from render functions.
-   Clean up timers/subscriptions in effects.
-   Show real backend errors in a user-friendly way.
-   Handle expired JWTs consistently.
-   Add loading indicators and disable duplicate form submissions.
-   Use pagination/filter query parameters rather than loading all
    records.
-   Do not leave dead buttons or fake UI interactions.
-   Do not show placeholder chart data as if it were real.

### 9.7 Dependency and environment rules

-   Check existing files and dependencies before adding new ones.
-   Do not install duplicate libraries that solve the same problem.
-   Do not use `latest` blindly.
-   Do not upgrade unrelated dependencies.
-   Keep secrets and local credentials in environment variables.
-   Provide `.env.example` with placeholder values only.
-   Never overwrite the user's existing files without inspecting them.
-   Do not change project structure or naming conventions without a
    reason.
-   Do not add Docker/Kubernetes/cloud deployment complexity beyond the
    agreed local setup.

------------------------------------------------------------------------

## 10. Common AI coding mistakes to actively prevent

The AI agent must check for these mistakes before claiming a feature is
complete.

### Backend mistakes

1.  **Writing directly to Redis before committing PostgreSQL data:** can
    create jobs for records that do not exist, or lose jobs during a
    crash. Use the transactional outbox.
2.  **Saving to PostgreSQL and then publishing once without recovery:**
    a crash between the two steps loses processing. Use an outbox
    publisher and reconciliation.
3.  **Using an in-memory `HashSet` for idempotency:** fails after
    restart and across multiple instances. Use a database unique
    constraint.
4.  **Using `synchronized` for distributed locking:** only coordinates
    threads in one JVM. Use database claims/leases.
5.  **Holding a transaction open during HTTP calls:** causes long locks
    and connection exhaustion. Claim in a short transaction, call
    externally outside it, then persist the result.
6.  **Retrying every HTTP error:** many `4xx` errors are permanent.
    Define retryable status codes.
7.  **Retrying immediately in a tight loop:** overloads the recipient
    and wastes workers. Persist a future retry time with backoff and
    jitter.
8.  **Using `Thread.sleep()` for backoff:** ties up worker threads. Use
    scheduled jobs.
9.  **Acknowledging Redis before saving the result:** a crash can lose
    the delivery state. Persist first, acknowledge after.
10. **Never recovering pending Redis messages:** crashed workers can
    leave messages stuck. Implement pending-entry recovery and database
    reconciliation.
11. **Assuming Redis is always available:** queue publishing must be
    retried from the outbox.
12. **Assuming a timeout means the recipient did not receive the
    request:** it may have processed the request but the response was
    lost. Use stable event IDs and at-least-once semantics.
13. **Not enforcing tenant ownership:** users may read or modify other
    users' data. Check ownership in service/repository queries.
14. **Returning JPA entities from controllers:** can expose internal
    fields and cause serialization/lazy-loading problems. Use DTOs.
15. **Using `double` for money:** use `BigDecimal` if monetary values
    are modeled.
16. **Catching exceptions and returning success:** never hide failures.
    Record a safe error and return the correct result.
17. **Creating duplicate attempts on duplicate queue messages:** use
    claim tokens/attempt uniqueness and idempotent transitions.
18. **Deleting endpoint rows referenced by deliveries:** preserve
    history with soft deletion or snapshots.
19. **Ignoring `Retry-After` on HTTP 429:** respect it when valid and
    within configured limits.
20. **No timeout or response-size limit:** a recipient can consume
    worker resources indefinitely.

### Frontend mistakes

1.  Building screens with hardcoded sample statistics and forgetting to
    connect APIs.
2.  Showing success notifications before the server confirms success.
3.  Forgetting loading, empty, error, and retry states.
4.  Sending the wrong HTTP method, path, or request body.
5.  Not attaching JWT to protected API requests.
6.  Exposing API secrets or signing secrets in the browser.
7.  Fetching every event/delivery at once instead of paginating.
8.  Failing to refresh a list after create/update/delete/retry.
9.  Not disabling buttons while a request is in progress, causing
    duplicate submissions.
10. Rendering untrusted error text as HTML.
11. Using array indexes as keys for changing lists.
12. Forgetting to handle expired/invalid authentication.
13. Leaving buttons that look functional but do nothing.
14. Showing an endpoint as successful merely because it was saved;
    endpoint configuration and delivery health are different concepts.

### AI agent workflow mistakes

1.  Generating the entire application in one response without compiling
    or testing.
2.  Replacing existing files without reading them first.
3.  Inventing class names, method names, dependencies, or API routes
    that do not exist.
4.  Updating a service but forgetting its controller, DTO, repository,
    tests, or frontend caller.
5.  Writing code against an assumed library version without checking the
    installed version.
6.  Ignoring compiler/test output and claiming the task is done.
7.  Making unrelated refactors while implementing a small feature.
8.  Leaving TODOs, mock implementations, or fake success responses
    without clearly identifying them.
9.  Creating comments that no longer match the code.
10. Claiming load-test performance without actually running a load test
    and reporting the environment and results.

------------------------------------------------------------------------

## 11. Testing requirements

Write tests as features are implemented. Do not postpone all tests until
the end.

### Backend unit and integration tests

Test at least:

-   Registration validation and password hashing.
-   Login and JWT-protected access.
-   Endpoint create/update/deactivate.
-   Subscription matching.
-   Event ingestion validation.
-   Duplicate idempotency key returns the original result.
-   One event creates the correct number of deliveries.
-   Event + delivery + outbox are committed together.
-   Successful `2xx` delivery.
-   Retryable `5xx` response.
-   Non-retryable `4xx` response.
-   Connection timeout.
-   Exponential backoff calculation and maximum delay.
-   Jitter bounds.
-   Maximum attempts and DLQ transition.
-   Manual retry authorization and duplicate-click protection.
-   Two workers competing for the same delivery.
-   Expired worker lease recovery.
-   Redis unavailable and later recovery.
-   Outbox publisher crash/retry behavior.
-   Endpoint deactivation while a delivery is pending.
-   API and endpoint-level rate limiting.
-   Tenant isolation.

Use Mockito for isolated unit tests. Use integration tests with real
PostgreSQL/Redis containers where practical (for example Testcontainers)
for transaction, constraint, and queue behavior. Do not mock every
integration behavior.

### Frontend tests

Test key flows:

-   Login form validation.
-   Protected routes.
-   Endpoint creation and validation.
-   Event list loading/error/empty states.
-   Delivery filters and pagination.
-   Manual retry success/failure.
-   Preventing duplicate form submissions.

### Load test

The assignment asks for at least 100 concurrent delivery jobs.

Use a repeatable tool such as k6, Gatling, or JMeter. Report:

-   Machine/CPU/RAM.
-   Application configuration.
-   Number of workers and concurrency limit.
-   Number of events and deliveries.
-   Test duration.
-   Throughput (requests/jobs per second).
-   p50, p95, and p99 response time.
-   Success/failure/timeout counts.
-   Queue backlog before and after.
-   Any bottlenecks or limitations.

Do not invent or estimate results. Run the test and report actual
measured values. Clearly distinguish simulated recipient endpoints from
real external services.

------------------------------------------------------------------------

## 12. Required documentation and deliverables

The final repository should contain:

``` text
README.md
docs/
  architecture.md
  architecture-diagram.png or .mmd
  er-diagram.png or .mmd
  api-testing.md
  load-test-report.md
  decisions.md
backend/
frontend/
docker-compose.yml
.env.example
```

Deliver:

1.  Complete source repository.
2.  Working React frontend.
3.  Working Spring Boot backend.
4.  PostgreSQL schema/migrations.
5.  Redis queue and worker implementation.
6.  ER diagram.
7.  Architecture diagram.
8.  Swagger/OpenAPI documentation.
9.  README with exact setup commands.
10. Automated tests and actual test results.
11. Load-test report with actual measurements.
12. Short demo showing successful delivery, failed delivery, automatic
    retry, DLQ, and manual retry.

------------------------------------------------------------------------

## 13. Local development and run instructions

Provide clear, verified commands for Windows PowerShell and, if useful,
macOS/Linux.

Expected local services:

-   PostgreSQL
-   Redis

Expected development processes:

-   Spring Boot API
-   Background delivery worker (can initially run in the same Spring
    Boot application under a separate component/profile, but keep its
    code isolated)
-   React development server

The README must explain:

1.  Prerequisites and versions.
2.  How to copy `.env.example` to `.env`.
3.  How to start PostgreSQL and Redis.
4.  How to run database migrations.
5.  How to start the backend.
6.  How to start the worker.
7.  How to start the frontend.
8.  How to open Swagger UI.
9.  How to run tests.
10. How to test an event with Postman.
11. How to simulate success, HTTP 500, and timeout recipients.

Never put real passwords, tokens, or secrets in documentation.

------------------------------------------------------------------------

## 14. Required AI agent working process

**Work in small, reviewable phases. Do not generate the whole project at
once.**

For each phase:

1.  Inspect the existing repository and report its current structure.
2.  Identify what already exists and what is missing.
3.  State the exact files to create or modify.
4.  Explain the implementation plan in a few bullets.
5.  Implement only the current phase.
6.  Keep code small, readable, and commented where the flow is
    non-obvious.
7.  Compile/build the affected project.
8.  Run relevant tests.
9.  Fix errors before moving on.
10. Summarize changed files, APIs, tests, and remaining work.
11. Give exact commands to run and verify the feature manually.

If a requirement is ambiguous, ask one focused question or state a safe,
reversible assumption. Do not silently invent business rules.

If a tool or command is unavailable, report that accurately and provide
the next practical step. Never claim a command, test, migration, or load
test succeeded unless it was actually run and its output checked.

### Phase order

  -----------------------------------------------------------------------
  Phase                   Scope                   Completion condition
  ----------------------- ----------------------- -----------------------
  0                       Inspect repository,     Existing project
                          confirm stack and       understood; plan
                          environment             documented

  1                       Project skeleton,       Services start and
                          Docker Compose,         backend connects
                          PostgreSQL, Redis       

  2                       User registration,      Auth APIs pass tests
                          login, JWT, security    

  3                       Endpoint CRUD and       Ownership and
                          subscriptions           validation tests pass

  4                       Event ingestion,        Event and matching
                          idempotency, database   delivery records
                          model                   persist

  5                       Transactional outbox    Outbox jobs publish and
                          and Redis publisher     recover

  6                       Worker, HTTP delivery,  Success/failure
                          attempt history         delivery works

  7                       Retry scheduler,        Retry and recovery
                          backoff, DLQ, manual    tests pass
                          retry                   

  8                       Rate limiting and       Multi-worker tests pass
                          concurrency controls    

  9                       React dashboard and API All screens use real
                          integration             APIs

  10                      Analytics, filtering,   Metrics match database
                          pagination              records

  11                      Full test suite and     Actual results
                          load test               documented

  12                      Diagrams, Swagger,      Deliverables complete
                          README, demo            
  -----------------------------------------------------------------------

Do not move to the next phase while the current phase has unresolved
build failures or broken core tests. If a later phase depends on a
design decision, explain it before implementing.

------------------------------------------------------------------------

## 15. Definition of done

A feature is complete only when all applicable items are true:

-   [ ] Code compiles/builds.
-   [ ] Relevant automated tests pass.
-   [ ] API contract and validation are documented.
-   [ ] Authorization and ownership checks are present.
-   [ ] Loading/error/empty UI states exist where relevant.
-   [ ] No fake data or placeholder success behavior remains.
-   [ ] Important code flow has concise comments.
-   [ ] Manual verification steps are provided.
-   [ ] No secrets are committed.
-   [ ] Known limitations are explicitly documented.

The project is not complete merely because the UI renders or an API
returns HTTP 200.

------------------------------------------------------------------------

## 16. First instruction to the AI coding agent

Start with **Phase 0 only**.

Inspect the repository and environment before changing files. Tell me:

1.  What files and folders already exist?
2.  Which Java, Maven, Node.js, npm, PostgreSQL, and Redis versions are
    available?
3.  Is the repository empty or does it contain an existing application?
4.  What needs to be installed or configured?
5.  What exact files and commands will Phase 1 require?

Do not generate the entire application yet. Do not overwrite existing
files. After reporting the inspection, wait for approval before making
Phase 1 changes.

**Main coding principle:** Build a reliable, understandable system with
small, tested steps. Prefer clear code and correct behavior over clever
abstractions or a large amount of generated code.
