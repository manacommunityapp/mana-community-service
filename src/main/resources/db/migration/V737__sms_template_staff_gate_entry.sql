-- SMS template for the code a domestic staff member shows the guard at the gate (Mana Gate).
-- The table has both the original columns (template_name, content, allowed_variables) and the
-- ones the code reads (name, body, variables); fill both so either reader finds the text.
DO $$
DECLARE
    msg TEXT := 'Your Mana Community gate entry code is {{otp}}. Show it to the security guard. Valid for {{expiry}} minutes.';
    cols TEXT := 'template_code, template_name, message_type, language, content, allowed_variables, status, version';
    vals TEXT;
BEGIN
    IF EXISTS (SELECT 1 FROM sms_template WHERE template_code = 'OTP_STAFF_GATE_ENTRY' AND language = 'EN') THEN
        RETURN;
    END IF;
    vals := format('%L, %L, %L, %L, %L, %L, %L, 1', 'OTP_STAFF_GATE_ENTRY', 'OTP Staff Gate Entry', 'OTP', 'EN', msg,
                   '["otp","expiry"]', 'ACTIVE');
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'sms_template' AND column_name = 'name') THEN
        cols := cols || ', name';  vals := vals || format(', %L', 'OTP Staff Gate Entry');
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'sms_template' AND column_name = 'body') THEN
        cols := cols || ', body';  vals := vals || format(', %L', msg);
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'sms_template' AND column_name = 'variables') THEN
        cols := cols || ', variables';  vals := vals || format(', %L', '["otp","expiry"]');
    END IF;
    EXECUTE format('INSERT INTO sms_template (%s) VALUES (%s)', cols, vals);
END $$;
