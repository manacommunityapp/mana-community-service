-- U706: Rollback for V706__social_hub_foundation.sql
-- Safe only before unified hub writes are approved/live, or after exporting
-- unified-only rows. Legacy tables are never touched by this rollback.

DROP TABLE IF EXISTS manacommunity.social_circle_legacy_map;
DROP TABLE IF EXISTS manacommunity.social_circle_join_request;
DROP TABLE IF EXISTS manacommunity.social_circle_invitation;
DROP TABLE IF EXISTS manacommunity.social_circle_member;
DROP TABLE IF EXISTS manacommunity.social_circle_capability;
DROP TABLE IF EXISTS manacommunity.social_circle;
