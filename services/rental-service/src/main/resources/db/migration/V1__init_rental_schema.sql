-- Rental Service Schema
-- Stores denormalized vehicle/customer snapshot fields for fast search without cross-DB joins
-- (Ready for Kafka event-driven sync later)

CREATE TABLE IF NOT EXISTS rentals (
    id BIGSERIAL PRIMARY KEY,
    vehicle_id BIGINT NOT NULL,
    vehicle_registration VARCHAR(50),
    vehicle_name VARCHAR(100),
    vehicle_manufacturer VARCHAR(100),
    customer_id BIGINT NOT NULL,
    customer_name VARCHAR(150),
    customer_phone VARCHAR(25),
    pickup_datetime TIMESTAMP NOT NULL,
    expected_return_datetime TIMESTAMP NOT NULL,
    actual_return_datetime TIMESTAMP,
    pickup_odometer INTEGER NOT NULL,
    return_odometer INTEGER,
    pickup_fuel_level VARCHAR(50) NOT NULL,
    return_fuel_level VARCHAR(50),
    agreed_rental_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    discount_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    additional_charges NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    total_rental_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    pickup_notes TEXT,
    return_notes TEXT,
    damage_notes TEXT,
    missing_accessories TEXT,
    total_kilometers INTEGER,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_rentals_vehicle ON rentals(vehicle_id);
CREATE INDEX IF NOT EXISTS idx_rentals_customer ON rentals(customer_id);
CREATE INDEX IF NOT EXISTS idx_rentals_status ON rentals(status);
CREATE INDEX IF NOT EXISTS idx_rentals_dates ON rentals(pickup_datetime, actual_return_datetime);
