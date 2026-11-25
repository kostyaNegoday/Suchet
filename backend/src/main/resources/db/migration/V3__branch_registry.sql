CREATE TABLE branch_type (
    code varchar(30) PRIMARY KEY,
    name varchar(100) NOT NULL
);

INSERT INTO branch_type (code, name) VALUES
    ('OFFICE', 'Почтовое отделение'),
    ('SORTING', 'Сортировочный центр'),
    ('WAREHOUSE', 'Склад');

INSERT INTO region (code, name) VALUES
    ('SAM', 'Самарская область'), ('TAT', 'Республика Татарстан'),
    ('MOW', 'Москва'), ('SPE', 'Санкт-Петербург')
ON CONFLICT DO NOTHING;

ALTER TABLE branch
    ADD COLUMN type_code varchar(30) NOT NULL DEFAULT 'OFFICE' REFERENCES branch_type (code),
    ADD COLUMN area numeric(12, 2) CHECK (area > 0),
    ADD COLUMN floors integer CHECK (floors BETWEEN 1 AND 200),
    ADD COLUMN opening_hours varchar(300),
    ADD COLUMN responsible_people varchar(500),
    ADD COLUMN photo_id uuid,
    ADD COLUMN photo_content_type varchar(30),
    ADD CONSTRAINT branch_photo_pair CHECK ((photo_id IS NULL) = (photo_content_type IS NULL));

ALTER TABLE user_branch DROP CONSTRAINT user_branch_branch_code_fkey;
ALTER TABLE user_branch ADD FOREIGN KEY (branch_code) REFERENCES branch (code) ON UPDATE CASCADE;
