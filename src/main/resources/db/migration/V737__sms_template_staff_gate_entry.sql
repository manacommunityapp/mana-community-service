-- SMS template for the code a domestic staff member shows the guard at the gate (Mana Gate).
-- sms_template differs between databases (the original columns template_name/content/
-- allowed_variables/version, the newer name/body/variables, or both), so only the columns that
-- exist are filled.
DO $$
DECLARE
    msg  TEXT := 'Your Mana Community gate entry code is {{otp}}. Show it to the security guard. Valid for {{expiry}} minutes.';
    vars TEXT := '["otp","expiry"]';
    cols TEXT := 'template_code, message_type, language, status';
    vals TEXT := format('%L, %L, %L, %L', 'OTP_STAFF_GATE_ENTRY', 'OTP', 'EN', 'ACTIVE');
    extra RECORD;
BEGIN
    IF EXISTS (SELECT 1 FROM sms_template WHERE template_code = 'OTP_STAFF_GATE_ENTRY' AND language = 'EN') THEN
        RETURN;
    END IF;
    FOR extra IN
        SELECT * FROM (VALUES
            ('name', format('%L', 'OTP Staff Gate Entry')),
            ('template_name', format('%L', 'OTP Staff Gate Entry')),
            ('body', format('%L', msg)),
            ('content', format('%L', msg)),
            ('variables', format('%L', vars)),
            ('allowed_variables', format('%L', vars)),
            ('version', '1'),
            ('created_at', 'NOW()'),
            ('updated_at', 'NOW()')
        ) AS c(col, val)
    LOOP
        IF EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_name = 'sms_template' AND column_name = extra.col
                     AND table_schema = current_schema()) THEN
            cols := cols || ', ' || extra.col;
            vals := vals || ', ' || extra.val;
        END IF;
    END LOOP;
    EXECUTE format('INSERT INTO sms_template (%s) VALUES (%s)', cols, vals);
END $$;
