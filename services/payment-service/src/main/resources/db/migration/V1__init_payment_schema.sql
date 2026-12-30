-- Payment Service Schema
-- Stores denormalized snapshot fields from rental-service to avoid cross-DB joins
-- (Ready for Kafka event-driven sync & payment gateway integration later)

CREATE TABLE IF NOT EXISTS payments (
    id BIGSERIAL PRIMARY KEY,
    rental_id BIGINT NOT NULL,
    vehicle_id BIGINT,
    vehicle_registration VARCHAR(50),
    vehicle_name VARCHAR(100),
    customer_id BIGINT,
    customer_name VARCHAR(150),
    customer_phone VARCHAR(25),
    rental_total_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    amount NUMERIC(12,2) NOT NULL,
    payment_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    payment_method VARCHAR(50) NOT NULL,
    reference_number VARCHAR(100),
    notes TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_payments_rental ON payments(rental_id);
CREATE INDEX IF NOT EXISTS idx_payments_vehicle ON payments(vehicle_id);
CREATE INDEX IF NOT EXISTS idx_payments_date ON payments(payment_datetime);
