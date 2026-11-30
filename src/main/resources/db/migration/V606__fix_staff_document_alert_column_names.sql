-- Match Hibernate's mapped names for StaffDocument's numeric alert suffix fields.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'staff_document'
           AND column_name = 'expiry_alert_sent30d'
    ) AND EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'staff_document'
           AND column_name = 'expiry_alert_sent_30d'
    ) THEN
        ALTER TABLE manacommunity.staff_document
            RENAME COLUMN expiry_alert_sent_30d TO expiry_alert_sent30d;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'staff_document'
           AND column_name = 'expiry_alert_sent7d'
    ) AND EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'staff_document'
           AND column_name = 'expiry_alert_sent_7d'
    ) THEN
        ALTER TABLE manacommunity.staff_document
            RENAME COLUMN expiry_alert_sent_7d TO expiry_alert_sent7d;
    END IF;
END $$;
