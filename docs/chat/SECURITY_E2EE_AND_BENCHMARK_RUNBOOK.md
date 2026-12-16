# Security Checklist, E2EE Evaluation & Developer / Benchmark Runbook

## 1. Security Verification Checklist

- [x] **JWT & Principal Derivation**: Both `CommWebSocketController` and hardened legacy `ChatWebSocketController` resolve caller identity from the STOMP `Principal` (`UserPrincipal`), rejecting missing principals or spoofed `senderId`/`userId` fields with `AccessDeniedException`.
- [x] **STOMP Subscription Authorization**: `StompSubscriptionInterceptor` authorizes `/topic/comm/conversation/{uuid}`, `/topic/comm/user/{userId}`, and `/topic/groups/{id}/messages` before permitting subscriptions.
- [x] **Community Isolation & Block Enforcement**: `CommEngineService` validates `CommunityMembershipService.isUserAuthorizedForCommunity`, enforces `broadcastOnly` roles, and blocks direct messaging when `CommBlockedUserRepository.isBlockedEitherWay` is true.
- [x] **XSS & PII Protection**: All message content, titles, descriptions, and report notes run through `HtmlSanitizer.sanitizePlainText` and `ChatModerationEngine.maskSensitiveInfo`.
- [x] **Rate Limiting**: Redis-backed sliding/fixed window (`CommRedisStateService.allowRate`) enforces 60 messages/min per user plus Nginx IP limits.
- [x] **Media Security**: Magic-byte validation + PE/ELF/EICAR signature check (`CommMediaProcessorService.isSafeBinaryPayload`), S3 SSE-S3 AES-256 encryption, and participant-checked presigned download URLs.
- [x] **Audit Logging**: Conversation creation/updates, membership changes, blocks/unblocks, moderation reports, and device revocations log to `AuditService` under `AuditModule.CHAT`.

## 2. E2EE Capability Design Evaluation

Conversations expose an `is_encrypted` flag (`comm_conversation.is_encrypted`) so high-privacy 1:1 threads can opt into client-side End-to-End Encryption without redesigning the transport layer:
- **Recommended Protocol**: Signal Protocol (X3DH + Double Ratchet) for 1:1 direct threads, and MLS (Messaging Layer Security, RFC 9420) or Sender Keys for bounded groups.
- **Server Role**: Store only per-device public Identity/PreKey bundles on `comm_device_session` metadata and forward ciphertext blobs inside `CommMessage.content` (`metadata.ciphertext = true`), excluding plaintext from server-side `search_tsv` indexing and link previews.

## 3. Developer Setup & Running Tests

### Backend (`mana-community-service`)
1. Ensure PostgreSQL 17 (`localhost:5432`, schema `manacommunity`) and Redis/Memurai (`127.0.0.1:6379`) are running.
2. Start backend locally (`application-local.yaml` runs Flyway `V700`–`V701`):
   ```powershell
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
   ```
3. Run Communication unit, security, migration, and Phase 2 tests:
   ```powershell
   .\mvnw.cmd test "-Dtest=FlywayMigrationValidationTest,EducationModuleFixesTest,ChatServiceTest,CommEngineServiceTest,CommWebSocketSecurityTest,CommPhase2Test"
   ```

### Web Frontend (`mana-community-app`)
```powershell
npm run dev
npx tsc --noEmit
npx vitest run src/services/chat/commService.test.ts src/services/chat/stompClient.test.ts
```

### Mobile App (`mana-community-mobile`)
```powershell
npm run typecheck
npx jest __tests__/commService.test.ts --runInBand
```

### k6 Load Benchmark (10,000 Concurrent WebSockets)
```bash
k6 run \
  -e BASE_URL=https://staging-api.manacommunity.app/api \
  -e WS_URL=wss://staging-api.manacommunity.app/ws/websocket \
  -e AUTH_TOKEN="<bearer-jwt>" \
  -e CONVERSATION_ID="<conv-uuid>" \
  scripts/loadtesting/comm_10k_ws_test.js
```
**Target SLOs Configured in `comm_10k_ws_test.js`**:
- WebSocket handshake/connect p95 `< 500ms`, p99 `< 1200ms` at 10,000 VUs
- Message send latency p95 `< 150ms`, p99 `< 400ms`
- Delivery success rate `> 99.5%`
