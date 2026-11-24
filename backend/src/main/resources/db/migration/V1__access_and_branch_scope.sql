CREATE TABLE region (
    code varchar(30) PRIMARY KEY,
    name varchar(160) NOT NULL
);

CREATE TABLE branch (
    code varchar(30) PRIMARY KEY,
    name varchar(160) NOT NULL,
    address varchar(240) NOT NULL,
    region_code varchar(30) NOT NULL REFERENCES region (code)
);
CREATE INDEX branch_region_code_idx ON branch (region_code);

CREATE TABLE app_user (
    username varchar(80) PRIMARY KEY,
    display_name varchar(160) NOT NULL,
    password_hash varchar(100) NOT NULL,
    role varchar(30) NOT NULL,
    region_code varchar(30) REFERENCES region (code),
    CHECK (role IN ('STAFF', 'BRANCH_MANAGER', 'MAINTENANCE', 'REGIONAL_MANAGER', 'ADMIN')),
    CHECK ((role = 'REGIONAL_MANAGER') = (region_code IS NOT NULL))
);

CREATE TABLE user_branch (
    username varchar(80) NOT NULL REFERENCES app_user (username) ON DELETE CASCADE,
    branch_code varchar(30) NOT NULL REFERENCES branch (code),
    PRIMARY KEY (username, branch_code)
);
