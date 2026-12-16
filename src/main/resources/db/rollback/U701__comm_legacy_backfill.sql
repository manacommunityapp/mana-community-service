-- U701: Manual rollback script for V701__comm_legacy_backfill.sql
DELETE FROM manacommunity.comm_message;
DELETE FROM manacommunity.comm_conversation_sequence;
DELETE FROM manacommunity.comm_conversation_member;
DELETE FROM manacommunity.comm_conversation WHERE legacy_id IS NOT NULL;
