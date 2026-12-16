# Mana Community Hub — Unified Communication Platform Architecture & Database ER

## 1. High-Level Multi-Node Architecture (10,000+ Concurrent WebSocket Scale)

```mermaid
flowchart LR
  Web["ReactJS Web App (/chat, FloatingChat)"] -->|HTTPS / WSS| ALB["AWS ALB + Nginx (ip_hash /ws, 3600s timeout)"]
  Mobile["React Native (iOS / Android)"] -->|HTTPS / WSS| ALB
  ALB --> API1["Spring Boot Node 1 (CommEngine + STOMP)"]
  ALB --> API2["Spring Boot Node 2 (CommEngine + STOMP)"]
  API1 --> PG[("PostgreSQL 17 (UUIDv7 + Monthly Partitions)")]
  API2 --> PG
  API1 <--> Redis[("Redis (Presence TTL, Typing, Member Cache, Rate Limit, Pub/Sub)")]
  API2 <--> Redis
  API1 --> S3[("AWS S3 Private Media + Presigned PUT/GET")]
  API1 --> Push["CommPushDispatcherService (FCM / APNs / Expo Fallback)"]
```

### Key Architectural Guarantees
1. **Commit-First Guarantee**: `CommEngineService` locks `comm_conversation_sequence` (`PESSIMISTIC_WRITE`), verifies `client_message_id` idempotency, commits `comm_message` + `comm_outbox_event` to PostgreSQL, and dispatches `MESSAGE_ACK` & `MESSAGE_NEW` strictly inside `TransactionSynchronization.afterCommit()`.
2. **Cross-Node STOMP Fanout**: `ChatEventRedisPublisher` broadcasts to `community:chat:events` over Redis Pub/Sub, consumed by every Spring Boot node via `ChatEventRedisSubscriber` for connected socket delivery.
3. **Redis Is Ephemeral State, Never Permanent Storage**: Presence (`chat:presence:*`), device active conversation (`chat:device:*`), typing (`comm:typing:*`), membership set (`comm:members:*`), unread cache, and sliding rate limits live in Redis with TTLs and graceful local fallback.

---

## 2. Database ER Diagram (`V700__comm_platform_core.sql` & `V701__comm_legacy_backfill.sql`)

```mermaid
erDiagram
  comm_conversation ||--o{ comm_conversation_member : has
  comm_conversation ||--|| comm_conversation_sequence : sequences
  comm_conversation ||--o{ comm_message : contains
  comm_message ||--o{ comm_attachment : attaches
  comm_message ||--o{ comm_message_reaction : reacts
  comm_message ||--o{ comm_message_edit_history : tracks
  comm_message ||--o{ comm_message_mention : mentions
  comm_message ||--o{ comm_message_delivery_receipt : delivers
  comm_message ||--o{ comm_message_read_receipt : reads
  comm_message ||--o{ comm_poll_vote : votes
  comm_conversation ||--o{ comm_group_invitation : invites
```

- **Monthly Partitioning**: `comm_message` and `comm_outbox_event` use native PostgreSQL `PARTITION BY RANGE (created_at)` with pre-provisioned partitions and composite PK `(id, created_at)`.
- **Time-Sortable Primary Keys**: `UuidV7Generator` issues RFC 9562 UUIDv7 IDs for monotonic B-tree index locality.
- **Full-Text Search**: `comm_message.search_tsv` maintained via Postgres `BEFORE INSERT OR UPDATE` trigger + GIN index (`idx_comm_message_tsv`).
- **Rollback Scripts**: Every migration includes paired rollback SQL (`U700__comm_platform_core.sql`, `U701__comm_legacy_backfill.sql`).

---

## 3. AWS Infrastructure Sizing & Monthly Cost Estimate (10,000 Concurrent Connections)

| Component | Recommended Sizing | Est. Monthly Cost (USD) |
| :--- | :--- | ---: |
| **Compute (Spring Boot API + WS Nodes)** | 3× `c6i.large` (or 3–6 ECS Fargate 2 vCPU / 4 GB auto-scaled tasks) | \$185 – \$270 |
| **Load Balancing** | 1× AWS ALB + Nginx edge reverse proxy (`worker_connections 16384`) | \$32 |
| **Database (PostgreSQL 17)** | RDS `db.r6g.large` Multi-AZ (2 vCPU, 16 GB RAM) + 200 GB gp3 + automated backups | \$290 |
| **Cache & Presence (Redis)** | ElastiCache `cache.r6g.large` (2-node replication group, TLS) | \$180 |
| **Media Storage & Transfer** | S3 Standard + Intelligent Tiering (SSE-S3 AES-256, 500 GB + CloudFront GET) | \$35 |
| **Push Notifications** | FCM + APNs HTTP/2 + Expo fallback + CloudWatch/Prometheus alerts | \$20 |
| **Estimated Total** | **10,000+ concurrent WS users, ~250 msg/sec peak** | **~\$742 – \$827 / mo** |
