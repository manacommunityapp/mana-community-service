-- A society chooses once who approves its expenses, but the choice was never applied to the accounting
-- module's own expenses, so those could not be recorded. Copy the choices already made to them.
INSERT INTO cfbos_approval_workflow (name, entity_type, community_id, is_active, created_by, created_at)
SELECT DISTINCT ON (w.community_id) w.name, 'EXPENSE', w.community_id, TRUE, w.created_by, now()
FROM cfbos_approval_workflow w
WHERE w.entity_type = 'SOCIETY_EXPENSE' AND w.is_active AND w.community_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM cfbos_approval_step s WHERE s.workflow_id = w.id)
  AND NOT EXISTS (SELECT 1 FROM cfbos_approval_workflow e
                  WHERE e.entity_type = 'EXPENSE' AND e.is_active AND e.community_id = w.community_id)
ORDER BY w.community_id, w.id DESC;

INSERT INTO cfbos_approval_step (workflow_id, step_order, approver_role, min_amount, max_amount,
                                 is_auto_approve, auto_approve_below, created_at)
SELECT e.id, s.step_order, s.approver_role, s.min_amount, s.max_amount, s.is_auto_approve, s.auto_approve_below, now()
FROM cfbos_approval_workflow e
JOIN LATERAL (SELECT w.id FROM cfbos_approval_workflow w
              WHERE w.entity_type = 'SOCIETY_EXPENSE' AND w.is_active AND w.community_id = e.community_id
                AND EXISTS (SELECT 1 FROM cfbos_approval_step x WHERE x.workflow_id = w.id)
              ORDER BY w.id DESC LIMIT 1) chosen ON TRUE
JOIN cfbos_approval_step s ON s.workflow_id = chosen.id
WHERE e.entity_type = 'EXPENSE' AND e.is_active
  AND NOT EXISTS (SELECT 1 FROM cfbos_approval_step x WHERE x.workflow_id = e.id);
