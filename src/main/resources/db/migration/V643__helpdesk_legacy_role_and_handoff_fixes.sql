-- Provide active resident tickets with a handoff code after V642 cleared invalid legacy codes.
UPDATE helpdesk_ticket
SET closure_otp = lpad(floor(random() * 1000000)::int::text, 6, '0')
WHERE closure_otp IS NULL AND status IN ('OPEN', 'IN_PROGRESS');

-- Backfill Create Ticket for existing community resident roles.
INSERT INTO role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, 'Create Ticket', NULL
FROM roles r
WHERE r.community_id IS NOT NULL
  AND upper(r.name) IN ('MEMBER', 'RESIDENT', 'OWNER', 'TENANT')
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions rp
      WHERE rp.role_id = r.id AND rp.permission_key = 'Create Ticket' AND rp.user_id IS NULL
  );
