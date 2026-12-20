INSERT INTO restaurant_tables (number, hall_type, capacity, near_window, active) VALUES
    ('M-01', 'MAIN', 2, TRUE, TRUE),
    ('M-02', 'MAIN', 2, TRUE, TRUE),
    ('M-03', 'MAIN', 2, FALSE, TRUE),
    ('M-04', 'MAIN', 2, FALSE, TRUE),
    ('M-05', 'MAIN', 4, TRUE, TRUE),
    ('M-06', 'MAIN', 4, TRUE, TRUE),
    ('M-07', 'MAIN', 4, FALSE, TRUE),
    ('M-08', 'MAIN', 4, FALSE, TRUE),
    ('M-09', 'MAIN', 6, FALSE, TRUE),
    ('M-10', 'MAIN', 6, TRUE, TRUE),
    ('M-11', 'MAIN', 8, FALSE, TRUE),
    ('M-12', 'MAIN', 10, FALSE, TRUE),
    ('V-01', 'VIP', 4, TRUE, TRUE),
    ('V-02', 'VIP', 6, TRUE, TRUE),
    ('V-03', 'VIP', 8, FALSE, TRUE),
    ('V-04', 'VIP', 12, FALSE, TRUE);

INSERT INTO reservations (
    table_id, guest_name, phone, email, guests_count, start_time, end_time,
    status, deposit_amount, base_deposit, day_multiplier, occupancy_multiplier,
    duration_multiplier, placement_multiplier, guest_multiplier, final_multiplier,
    occupied_tables, total_tables, occupancy_percent, raw_amount, rounded_amount,
    deposit_explanation, created_at
)
SELECT id, 'Test Guest 1', '+70000000001', 'guest1@example.com', 2,
       CURRENT_DATE + INTERVAL '1 day 19 hours', CURRENT_DATE + INTERVAL '1 day 20 hours',
       'CONFIRMED', 1000, 1000, 1, 1, 1, 1, 1, 1,
       0, 16, 0, 1000, 1000, 'Seed reservation for demo data', LOCALTIMESTAMP
FROM restaurant_tables WHERE number = 'M-01';

INSERT INTO reservations (
    table_id, guest_name, phone, email, guests_count, start_time, end_time,
    status, deposit_amount, base_deposit, day_multiplier, occupancy_multiplier,
    duration_multiplier, placement_multiplier, guest_multiplier, final_multiplier,
    occupied_tables, total_tables, occupancy_percent, raw_amount, rounded_amount,
    deposit_explanation, created_at
)
SELECT id, 'Test Guest 2', '+70000000002', 'guest2@example.com', 4,
       CURRENT_DATE + INTERVAL '1 day 19 hours', CURRENT_DATE + INTERVAL '1 day 21 hours',
       'CONFIRMED', 4000, 1000, 1, 1, 1, 1, 4, 4,
       0, 16, 0, 4000, 4000, 'Seed reservation for demo data', LOCALTIMESTAMP
FROM restaurant_tables WHERE number = 'M-05';
