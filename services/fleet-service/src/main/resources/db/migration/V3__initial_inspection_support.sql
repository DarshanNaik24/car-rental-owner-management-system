-- Allow rental_id to be NULL for vehicle-level INITIAL (default) inspections
ALTER TABLE inspections ALTER COLUMN rental_id DROP NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idx_inspections_vehicle_initial
    ON inspections(vehicle_id)
    WHERE rental_id IS NULL AND type = 'INITIAL';
