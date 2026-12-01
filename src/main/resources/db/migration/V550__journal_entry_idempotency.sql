-- V550: Partial unique index on journal entries so a retry of the same source document
-- cannot create a second posted entry. Only applies when all three source fields are set.

CREATE UNIQUE INDEX IF NOT EXISTS uq_journal_entry_source
    ON cfbos_journal_entry (source_module, source_document_type, source_document_id)
    WHERE source_module IS NOT NULL
      AND source_document_type IS NOT NULL
      AND source_document_id IS NOT NULL;
