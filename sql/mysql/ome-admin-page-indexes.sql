ALTER TABLE ome_fridge_session ADD INDEX idx_admin_page (tenant_id, deleted, id);
ALTER TABLE ome_observation ADD INDEX idx_admin_page (tenant_id, deleted, id);
