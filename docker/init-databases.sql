-- Automatically creates one PostgreSQL database per microservice
-- Executed once when the postgres volume is first initialized

CREATE DATABASE fleet_db;
CREATE DATABASE customer_db;
CREATE DATABASE rental_db;
CREATE DATABASE payment_db;
