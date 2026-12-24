-- The uploaded file behind each tenant KYC document, so the committee reviews the actual document.
ALTER TABLE tenant_documents ADD COLUMN IF NOT EXISTS media_id UUID;
