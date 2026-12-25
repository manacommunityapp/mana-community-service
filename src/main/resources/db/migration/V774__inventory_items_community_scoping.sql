-- Scope legacy inventory_items records to a community so InventoryController, AssetAuditController,
-- MaintenanceController, and AssetFinanceDashboardService cannot leak or mutate items across societies.
ALTER TABLE IF EXISTS inventory_items
    ADD COLUMN IF NOT EXISTS community_id BIGINT;

CREATE INDEX IF NOT EXISTS idx_inventory_items_community_id
    ON inventory_items (community_id);
