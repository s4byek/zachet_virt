ALTER TABLE reservations ADD CONSTRAINT reservation_same_day
    CHECK (start_time::date = end_time::date);
