-- The notification orchestrator sends SMS with GENERIC_NOTIFICATION and safety alerts use
-- SAFETY_ALERT. Without these rows every such SMS fails with "SMS template not found".
INSERT INTO sms_template (template_code, name, message_type, language, body, status)
SELECT code, name, msg_type, 'EN', body, 'ACTIVE' FROM (VALUES
  ('GENERIC_NOTIFICATION', 'Generic Notification', 'TRANSACTIONAL', '{{title}}: {{body}}'),
  ('SAFETY_ALERT',         'Safety Alert',         'SECURITY',      '{{message}}')
) AS t(code, name, msg_type, body)
WHERE NOT EXISTS (SELECT 1 FROM sms_template st WHERE st.template_code = t.code AND st.language = 'EN');
