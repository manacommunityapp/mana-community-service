-- U700: Manual rollback script for V700__comm_platform_core.sql
-- Execute only in planned maintenance windows; does not touch legacy chat_* tables.

DROP TRIGGER IF EXISTS trg_comm_message_tsv ON manacommunity.comm_message;
DROP FUNCTION IF EXISTS manacommunity.comm_message_tsv_trigger();

DROP TABLE IF EXISTS manacommunity.comm_poll_vote CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_starred_message CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_outbox_event CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_user_preference CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message_report CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_blocked_user CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_device_session CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_group_invitation CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message_mention CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message_edit_history CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message_reaction CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message_read_receipt CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message_delivery_receipt CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_attachment CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_message CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_conversation_sequence CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_conversation_member CASCADE;
DROP TABLE IF EXISTS manacommunity.comm_conversation CASCADE;
