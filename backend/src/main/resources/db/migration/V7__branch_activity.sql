CREATE TABLE branch_activity (
    branch_code varchar(30) NOT NULL REFERENCES branch (code) ON UPDATE CASCADE,
    month date NOT NULL CHECK (EXTRACT(DAY FROM month) = 1),
    visitors bigint CHECK (visitors >= 0),
    shipments bigint CHECK (shipments >= 0),
    cargo_kg numeric(15, 3) CHECK (cargo_kg >= 0),
    heated_area numeric(12, 2) CHECK (heated_area > 0),
    gas_kwh_per_m3 numeric(10, 5) CHECK (gas_kwh_per_m3 > 0),
    gas_source varchar(200),
    demo boolean NOT NULL DEFAULT false,
    PRIMARY KEY (branch_code, month),
    CHECK ((gas_kwh_per_m3 IS NULL) = (gas_source IS NULL))
);
