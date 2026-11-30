-- V595: Revert two renames from V594 that were applied to columns with explicit @Column(name=...) annotations.
-- V594 should have excluded them but missed the annotations. These columns must keep their original names.

DO $$
BEGIN
  -- finops.resident_channel_profiles: fcm_p90ms → fcm_p90_ms
  -- Entity has @Column(name = "fcm_p90_ms") so V594 rename was wrong.
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='finops' AND table_name='resident_channel_profiles' AND column_name='fcm_p90ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='finops' AND table_name='resident_channel_profiles' AND column_name='fcm_p90_ms') THEN
      ALTER TABLE finops.resident_channel_profiles DROP COLUMN fcm_p90ms;
    ELSE
      ALTER TABLE finops.resident_channel_profiles RENAME COLUMN fcm_p90ms TO fcm_p90_ms;
    END IF;
  END IF;

  -- manacommunity.market_cluster_listing: s2cell_id_l13 → s2_cell_id_l13
  -- Entity has @Column(name = "s2_cell_id_l13") so V594 rename was wrong.
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='market_cluster_listing' AND column_name='s2cell_id_l13') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='market_cluster_listing' AND column_name='s2_cell_id_l13') THEN
      ALTER TABLE manacommunity.market_cluster_listing DROP COLUMN s2cell_id_l13;
    ELSE
      ALTER TABLE manacommunity.market_cluster_listing RENAME COLUMN s2cell_id_l13 TO s2_cell_id_l13;
    END IF;
  END IF;
END $$;
