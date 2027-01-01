-- V8: WhatsApp sending (LA-16). The id Meta gives each sent message ("wamid..."): delivery
-- statuses arrive later by webhook carrying this id, and it is what Meta support asks for.
ALTER TABLE notifications ADD COLUMN provider_message_id TEXT;
