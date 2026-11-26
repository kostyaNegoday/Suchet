ALTER TABLE branch ADD COLUMN directory_source varchar(250);
ALTER TABLE branch ADD COLUMN directory_as_of date;
ALTER TABLE resource_tariff ADD COLUMN source_kind varchar(20) NOT NULL DEFAULT 'MANUAL'
    CHECK (source_kind IN ('MANUAL', 'DEMO', 'OFFICIAL'));
ALTER TABLE meter_reading ADD COLUMN demo boolean NOT NULL DEFAULT false;

CREATE TABLE demo_dataset (
    name varchar(100) PRIMARY KEY
);

INSERT INTO region (code, name) VALUES ('MOS', 'Московская область') ON CONFLICT DO NOTHING;
