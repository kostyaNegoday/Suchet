CREATE TEMP TABLE analytics_demo_sites ON COMMIT DROP AS
SELECT 'DEMO-EN-' || lpad(n::text, 2, '0') AS code, n,
       CASE WHEN n <= 4 THEN 'OFFICE' ELSE 'SORTING' END AS type,
       CASE WHEN n <= 4 THEN 90 + 23 * n ELSE 260 + 39 * n END AS area
FROM generate_series(1, 8) AS n;

INSERT INTO branch (code, name, address, region_code, type_code, area, floors)
SELECT code, CASE WHEN type = 'OFFICE' THEN 'Учебное отделение ' ELSE 'Учебный сортировочный центр ' END || n,
       'Учебный объект, Самарская область', 'SAM', type, area, 1
FROM analytics_demo_sites;

INSERT INTO branch_activity (branch_code, month, visitors, shipments, cargo_kg, heated_area, demo)
SELECT code, month, CASE WHEN type = 'OFFICE' THEN (ARRAY[1450, 1600, 2600, 800])[n] + mod(i * 29, 100) END,
       CASE WHEN type = 'OFFICE' THEN 350 + n * 70 + i * 8 ELSE 2100 + n * 500 + i * 26 END,
       CASE WHEN type = 'SORTING' THEN (ARRAY[4900, 12200, 7900, 4400])[n - 4] + i * 45 END, area, true
FROM analytics_demo_sites
CROSS JOIN LATERAL (SELECT i, (DATE '2026-01-01' + i * INTERVAL '1 month')::date AS month
                   FROM generate_series(0, 9) AS i) AS months;

INSERT INTO meter (branch_code, resource, unit, serial_number, installed_on)
SELECT code, resource, unit, code || '-' || resource, DATE '2025-01-01'
FROM analytics_demo_sites CROSS JOIN (VALUES ('ELECTRICITY', 'KWH'), ('HEAT', 'KWH')) AS resources(resource, unit);

INSERT INTO resource_tariff (branch_code, resource, unit, effective_on, rate, source_kind)
SELECT code, resource, 'KWH', DATE '2025-01-01', rate, 'DEMO'
FROM analytics_demo_sites CROSS JOIN (VALUES ('ELECTRICITY', 8.25), ('HEAT', 2.10)) AS rates(resource, rate);

WITH monthly AS (
    SELECT meter.id, i, (DATE '2025-01-01' + i * INTERVAL '1 month')::date AS day,
           CASE WHEN meter.resource = 'ELECTRICITY' THEN
               area * (ARRAY[4, 5, 3, 6, 7, 5, 4, 6])[n] + mod(i, 2) * 22
               + CASE WHEN i = 21 AND n = 1 THEN 560 WHEN i = 21 AND n = 5 THEN 3100 ELSE 0 END
           ELSE
               (area * (ARRAY[20, 19, 16, 10, 4, 2, 1, 1, 3, 10, 17, 21])[1 + mod(i, 12)]
               * (ARRAY[11, 14, 7, 6, 14, 7, 15, 8])[n]) / 10
           END AS consumption
    FROM meter JOIN analytics_demo_sites ON meter.branch_code = code
    CROSS JOIN generate_series(0, 22) AS i
)
INSERT INTO meter_reading (meter_id, reading_on, reading_value, author, demo)
SELECT id, day, 100000 + COALESCE(sum(consumption) OVER
    (PARTITION BY id ORDER BY i ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0), 'admin', true
FROM monthly;

INSERT INTO user_branch (username, branch_code)
VALUES ('maintenance-scenario', 'DEMO-EN-01'), ('maintenance-scenario', 'DEMO-EN-05');
