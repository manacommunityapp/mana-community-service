-- The notification orchestrator sends SMS with GENERIC_NOTIFICATION and safety alerts use
-- SAFETY_ALERT. Without these rows every such SMS fails with "SMS template not found".
INSERT INTO sms_template (template_code, template_name, message_type, language, content, allowed_variables, status, version)
SELECT code, name, msg_type, 'EN', body, vars, 'ACTIVE', 1 FROM (VALUES
  ('GENERIC_NOTIFICATION', 'Generic Notification', 'TRANSACTIONAL', '{{title}}: {{body}}', '["title","body"]'),
  ('SAFETY_ALERT',         'Safety Alert',         'SECURITY',      '{{message}}',         '["message"]')
) AS t(code, name, msg_type, body, vars)
WHERE NOT EXISTS (SELECT 1 FROM sms_template st WHERE st.template_code = t.code AND st.language = 'EN');
