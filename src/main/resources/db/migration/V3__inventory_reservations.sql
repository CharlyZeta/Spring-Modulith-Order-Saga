-- V3__inventory_reservations.sql
-- One row per order: makes the inventory listeners idempotent under at-least-once delivery.
CREATE TABLE inventory_reservations (
    order_id VARCHAR(64) PRIMARY KEY,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
