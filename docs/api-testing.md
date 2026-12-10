# API Testing & Recipient Simulation Guide

## 1. Register & Login (PowerShell)
```powershell
$reg = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/auth/register" `
  -ContentType "application/json" `
  -Body '{"name":"Alice","email":"alice@example.com","password":"password123"}'

$token = $reg.accessToken
$headers = @{ Authorization = "Bearer $token" }
```

## 2. Create a Webhook Endpoint
```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/endpoints" `
  -Headers $headers -ContentType "application/json" `
  -Body '{"name":"Local Test Hook","url":"http://localhost:9000/webhook","rateLimitPerSecond":10,"eventTypes":["order.created"]}'
```

## 3. Ingest an Event with Idempotency-Key
```powershell
$eventHeaders = @{
  Authorization = "Bearer $token"
  "Idempotency-Key" = "order-ORD1024"
}
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/events" `
  -Headers $eventHeaders -ContentType "application/json" `
  -Body '{"event_type":"order.created","source":"ecommerce","payload":{"order_id":"ORD1024","amount":2500}}'
```
Re-running the exact same request returns `200 OK` with `"deduplicated": true` and does not create duplicate deliveries.

## 4. Simulating Recipient Responses Locally
Start a quick local Node.js test receiver on port `9000`:
- **Success (`200 OK`):**
  ```powershell
  node -e "require('http').createServer((req,res)=>{res.writeHead(200);res.end('ok')}).listen(9000)"
  ```
- **Transient Failure (`500 Internal Server Error` -> Automatic Retry -> DLQ after 5 attempts):**
  ```powershell
  node -e "require('http').createServer((req,res)=>{res.writeHead(500);res.end('err')}).listen(9000)"
  ```
- **Timeout (exceeds `10s` `WEBHOOK_HTTP_REQUEST_TIMEOUT_MS`):**
  ```powershell
  node -e "require('http').createServer((req,res)=>{setTimeout(()=>{res.writeHead(200);res.end('late')},15000)}).listen(9000)"
  ```

## 5. Inspect DLQ and Trigger Manual Retry
```powershell
$dlq = Invoke-RestMethod -Method Get -Uri "http://localhost:8080/api/v1/deliveries/dead-letter" -Headers $headers
$deliveryId = $dlq.items[0].id
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/deliveries/$deliveryId/retry" -Headers $headers
```
