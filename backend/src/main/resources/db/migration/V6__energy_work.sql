CREATE TABLE energy_work (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    branch_code varchar(30) NOT NULL REFERENCES branch (code) ON UPDATE CASCADE,
    resource varchar(20) NOT NULL,
    unit varchar(20) NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL CHECK (period_end > period_start),
    before_consumption numeric NOT NULL CHECK (before_consumption >= 0),
    baseline numeric NOT NULL CHECK (baseline >= 0),
    valuation_rate numeric(18, 6),
    rate_source varchar(20),
    recommendation varchar(500) NOT NULL,
    demo boolean NOT NULL DEFAULT false,
    created_by varchar(80) NOT NULL REFERENCES app_user (username),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    assigned_to varchar(80) NOT NULL REFERENCES app_user (username),
    due_on date NOT NULL CHECK (due_on >= period_end),
    completed_on date CHECK (completed_on >= period_end),
    completed_at timestamptz,
    completed_by varchar(80) REFERENCES app_user (username),
    completion_comment varchar(1000),
    photo_id uuid,
    photo_content_type varchar(30),
    UNIQUE (branch_code, resource, unit, period_start),
    CHECK ((valuation_rate IS NULL) = (rate_source IS NULL)),
    CHECK ((completed_on IS NULL AND completed_at IS NULL AND completed_by IS NULL
            AND completion_comment IS NULL AND photo_id IS NULL AND photo_content_type IS NULL)
        OR (completed_on IS NOT NULL AND completed_at IS NOT NULL AND completed_by IS NOT NULL
            AND completion_comment IS NOT NULL AND photo_id IS NOT NULL AND photo_content_type IS NOT NULL))
);

CREATE TABLE energy_work_meter (
    work_id bigint NOT NULL REFERENCES energy_work (id),
    meter_id bigint NOT NULL REFERENCES meter (id),
    PRIMARY KEY (work_id, meter_id)
);

CREATE TABLE energy_work_evidence (
    work_id bigint NOT NULL REFERENCES energy_work (id),
    meter_id bigint NOT NULL REFERENCES meter (id),
    start_on date NOT NULL,
    end_on date NOT NULL,
    first_id bigint NOT NULL REFERENCES meter_reading (id),
    last_id bigint NOT NULL REFERENCES meter_reading (id),
    first_value numeric(20, 6) NOT NULL,
    last_value numeric(20, 6) NOT NULL,
    first_demo boolean NOT NULL,
    last_demo boolean NOT NULL,
    PRIMARY KEY (work_id, meter_id)
);
