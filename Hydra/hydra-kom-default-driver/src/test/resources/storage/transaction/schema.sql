CREATE TABLE hydra_uofs_journal (
    guid VARCHAR(64) PRIMARY KEY,
    bucket_guid VARCHAR(64) NOT NULL,
    journal_type VARCHAR(32) NOT NULL,
    journal_status VARCHAR(32) NOT NULL,
    path VARCHAR(256) NOT NULL,
    begin_time TIMESTAMP NOT NULL,
    ext_config VARCHAR(256)
);
