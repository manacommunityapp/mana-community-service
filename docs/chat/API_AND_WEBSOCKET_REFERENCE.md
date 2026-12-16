# Mana Community Hub — Communication REST API & WebSocket Event Reference

## 1. Unified REST API (`/api/comm`)

All endpoints require an authenticated JWT (`Authorization: Bearer <token>` or HttpOnly web cookie) and enforce conversation membership + community isolation. Conversation path `{id}` accepts both UUIDv7 and numeric `legacy_id`.

| Method & Path | Purpose |
| :--- | :--- |
| `GET /api/comm/conversations?filter=ALL|UNREAD|DIRECT|GROUPS|CHANNELS|ARCHIVED` | List active user conversations with unread counts and privacy-filtered presence |
| `POST /api/comm/conversations` | Create any of 11 conversation types (`DIRECT`, `GROUP`, `COMMUNITY`, `SCHOOL_GROUP`, `SPORTS_GROUP`, `EVENT_GROUP`, `VENDOR_CUSTOMER`, `ADMIN_BROADCAST`, `INTER_COMMUNITY`, `CONTEXTUAL`, `SAVED_NOTES`) |
| `POST /api/comm/conversations/direct` | Find or start 1:1 DM (checks `CommBlockedUser` & `allowNonContactDm`) |
| `POST /api/comm/conversations/saved-notes` | Get or create user's personal Saved Messages thread |
| `POST /api/comm/context/open` | Open or create idempotent thread bound to any of the 10 Mana business modules (`CommContextType`) |
| `GET /api/comm/conversations/{id}/messages?beforeSeq=&afterSeq=&limit=40` | Cursor-based pagination & incremental catch-up |
| `POST /api/comm/conversations/{id}/messages` | Idempotent send (`clientMessageId`), transactional `seqNo`, mentions, attachments |
| `PATCH /api/comm/conversations/{id}/messages/{messageId}` | Edit message content + append to `comm_message_edit_history` |
| `DELETE /api/comm/conversations/{id}/messages/{messageId}?scope=EVERYONE|FOR_ME` | Soft delete for everyone (sender/admin) or hide for caller (`FOR_ME`) |
| `POST /api/comm/conversations/{id}/messages/{messageId}/pin` | Pin/unpin message |
| `POST /api/comm/messages/{messageId}/star` | Toggle user bookmark star |
| `POST /api/comm/messages/{messageId}/forward` | Forward message + attachments to target conversations |
| `POST /api/comm/conversations/{id}/messages/{messageId}/reactions` | Toggle emoji reaction |
| `POST /api/comm/conversations/{id}/messages/{messageId}/poll/vote` | Cast or toggle poll vote |
| `POST /api/comm/conversations/{id}/read` | Advance `last_read_seq`, reset Redis unread, emit `MESSAGE_READ` |
| `GET /api/comm/messages/search?q=&conversationId=` | Full-text message search across authorized conversations |
| `GET /api/comm/conversations/{id}/media` & `/documents` | Conversation media gallery & shared documents list |
| `POST /api/comm/attachments/presign` & `POST /api/comm/conversations/{id}/attachments/upload` | S3 direct upload & AV-scanned multipart upload |
| `GET /api/comm/attachments/{attachmentId}/download-url` | Authorized short-lived pre-signed GET URL (blocks `INFECTED` files & non-members) |
| `POST/DELETE/GET /api/comm/blocks` | Block / unblock users |
| `POST /api/comm/reports` | Report message for moderation |
| `GET/PUT /api/comm/preferences` | User chat privacy, read receipts, Enter-to-send, quiet hours |
| `POST/GET/DELETE /api/comm/devices/*` | Push device registration, active device list, token revocation |

## 2. Admin Governance API (`/api/admin/communication`)

Requires `SUPER_ADMIN`, `ADMIN`, or `COMMUNITY_ADMIN`.
- `GET /api/admin/communication/overview` — Live conversation, broadcast channel, open report, WebSocket connection, and device counts.
- `GET /api/admin/communication/reports` & `PATCH /api/admin/communication/reports/{reportId}` — Review reports and optionally remove offending messages (`MODERATED`).
- `POST /api/admin/communication/broadcast` — Dispatch official community or inter-community broadcast announcement.

## 3. STOMP WebSocket Destinations & 14 Events

- **Client Commands**: `/app/comm/command` (uses authenticated `Principal`, never payload `senderId`), `/app/comm/device/heartbeat` (updates active `viewingConversationId` to suppress redundant pushes).
- **Authorized Subscriptions (`StompSubscriptionInterceptor`)**:
  - `/topic/comm/user/{userId}` — Only subscribable by `{userId}`
  - `/topic/comm/conversation/{uuid}` — Only subscribable by active conversation members
  - `/topic/presence/{userId}` — Online / last-seen updates

| Event | Direction | Meaning |
| :--- | :--- | :--- |
| `MESSAGE_SEND` | Client -> Server | Send new message with `clientMessageId` |
| `MESSAGE_ACK` | Server -> Sender | Confirms PostgreSQL commit + assigned `seqNo` (or `deduplicated: true`) |
| `MESSAGE_NEW` | Server -> Conversation/Users | Broadcast committed message |
| `MESSAGE_DELIVERED` | Client <-> Server | Device delivery acknowledgment |
| `MESSAGE_READ` | Client <-> Server | Read cursor / receipt update |
| `TYPING_START` / `TYPING_STOP` | Client <-> Server | 6-second TTL Redis typing indicator |
| `USER_PRESENCE` | Client <-> Server | Online heartbeat & offline expiration transition |
| `MESSAGE_EDIT` | Client <-> Server | Live edited message update / poll vote / pin update |
| `MESSAGE_DELETE` | Client <-> Server | Delete-for-everyone tombstone event |
| `REACTION_ADD` / `REACTION_REMOVE` | Client <-> Server | Emoji reaction updates |
| `SYNC_REQUEST` / `SYNC_COMPLETE` | Client <-> Server | Reconnect incremental catch-up (`afterSeq`) |
