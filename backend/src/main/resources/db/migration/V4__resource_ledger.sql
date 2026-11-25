CREATE TABLE meter (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    branch_code varchar(30) NOT NULL REFERENCES branch (code) ON UPDATE CASCADE,
    resource varchar(20) NOT NULL,
    unit varchar(20) NOT NULL,
    serial_number varchar(100) NOT NULL,
    installed_on date NOT NULL,
    retired_on date,
    replaces_id bigint UNIQUE REFERENCES meter (id),
    UNIQUE (branch_code, resource, serial_number),
    CHECK (retired_on IS NULL OR retired_on >= installed_on),
    CHECK ((resource = 'ELECTRICITY' AND unit = 'KWH')
        OR (resource = 'HEAT' AND unit IN ('GCAL', 'KWH'))
        OR (resource IN ('WATER', 'GAS') AND unit = 'M3'))
);

CREATE TABLE resource_tariff (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    branch_code varchar(30) NOT NULL REFERENCES branch (code) ON UPDATE CASCADE,
    resource varchar(20) NOT NULL,
    unit varchar(20) NOT NULL,
    effective_on date NOT NULL,
    rate numeric(18, 6) NOT NULL CHECK (rate >= 0),
    UNIQUE (branch_code, resource, unit, effective_on),
    CHECK ((resource = 'ELECTRICITY' AND unit = 'KWH')
        OR (resource = 'HEAT' AND unit IN ('GCAL', 'KWH'))
        OR (resource IN ('WATER', 'GAS') AND unit = 'M3'))
);

CREATE TABLE meter_reading (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id bigint NOT NULL REFERENCES meter (id),
    reading_on date NOT NULL,
    reading_value numeric(20, 6) NOT NULL CHECK (reading_value >= 0),
    author varchar(80) NOT NULL REFERENCES app_user (username),
    photo_id uuid,
    photo_content_type varchar(30),
    UNIQUE (meter_id, reading_on),
    CHECK ((photo_id IS NULL) = (photo_content_type IS NULL))
);

CREATE TABLE reading_correction (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reading_id bigint NOT NULL REFERENCES meter_reading (id),
    previous_value numeric(20, 6) NOT NULL,
    corrected_value numeric(20, 6) NOT NULL,
    author varchar(80) NOT NULL REFERENCES app_user (username),
    reason varchar(500) NOT NULL,
    corrected_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX reading_correction_reading_id_idx ON reading_correction (reading_id, id);
