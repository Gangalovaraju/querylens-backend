-- =============================================================
--  QueryLens — PostgreSQL Database Init Script
--  Developer : Ganga Lova Raju Yerikireddy
--  GitHub    : https://github.com/gangalovaraju
--  Run this ONCE against a fresh PostgreSQL database.
--  Tested on PostgreSQL 15+
-- =============================================================

-- Create database (run as superuser outside of a transaction)
-- CREATE DATABASE querylens;
-- \c querylens

-- Extensions
CREATE EXTENSION IF NOT EXISTS pg_trgm;    -- for trigram-based LIKE optimization demos
CREATE EXTENSION IF NOT EXISTS pgcrypto;   -- for gen_random_uuid()

-- =============================================================
--  DEMO SCHEMA — simulates a real multi-tenant HVAC + Loan system
--  This gives the optimizer real tables to EXPLAIN against.
-- =============================================================

-- ──────────────────────────────────────────────────────────────
--  Tenants (multi-tenant anchor table)
-- ──────────────────────────────────────────────────────────────
CREATE TABLE tenants (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    slug        VARCHAR(60)  NOT NULL UNIQUE,
    plan        VARCHAR(20)  NOT NULL DEFAULT 'free' CHECK (plan IN ('free','pro','enterprise')),
    is_active   BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- ──────────────────────────────────────────────────────────────
--  Users (shared table, tenant-scoped)
-- ──────────────────────────────────────────────────────────────
CREATE TABLE users (
    id          BIGSERIAL PRIMARY KEY,
    tenant_id   BIGINT       NOT NULL REFERENCES tenants(id),
    email       VARCHAR(200) NOT NULL,
    full_name   VARCHAR(120) NOT NULL,
    role        VARCHAR(40)  NOT NULL DEFAULT 'user',
    is_active   BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, email)
);

-- ──────────────────────────────────────────────────────────────
--  Orders (large table — primary optimizer demo target)
-- ──────────────────────────────────────────────────────────────
CREATE TABLE orders (
    id             BIGSERIAL PRIMARY KEY,
    tenant_id      BIGINT         NOT NULL REFERENCES tenants(id),
    user_id        BIGINT         NOT NULL REFERENCES users(id),
    status         VARCHAR(30)    NOT NULL DEFAULT 'PENDING'
                                  CHECK (status IN ('PENDING','PROCESSING','COMPLETED','CANCELLED','REFUNDED')),
    total_amount   NUMERIC(12,2)  NOT NULL DEFAULT 0,
    currency       CHAR(3)        NOT NULL DEFAULT 'USD',
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

-- ──────────────────────────────────────────────────────────────
--  Products
-- ──────────────────────────────────────────────────────────────
CREATE TABLE categories (
    id         BIGSERIAL PRIMARY KEY,
    tenant_id  BIGINT      NOT NULL REFERENCES tenants(id),
    name       VARCHAR(80) NOT NULL,
    slug       VARCHAR(80) NOT NULL,
    UNIQUE (tenant_id, slug)
);

CREATE TABLE products (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    BIGINT         NOT NULL REFERENCES tenants(id),
    category_id  BIGINT         REFERENCES categories(id),
    name         VARCHAR(200)   NOT NULL,
    description  TEXT,
    price        NUMERIC(10,2)  NOT NULL,
    stock_qty    INT            NOT NULL DEFAULT 0,
    status       VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE','ARCHIVED')),
    created_at   TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    -- Full-text search column (generated, stored)
    ts_name      TSVECTOR GENERATED ALWAYS AS (to_tsvector('english', name)) STORED
);

-- ──────────────────────────────────────────────────────────────
--  HVAC Jobs (ServiceGee-style)
-- ──────────────────────────────────────────────────────────────
CREATE TABLE technicians (
    id         BIGSERIAL PRIMARY KEY,
    tenant_id  BIGINT      NOT NULL REFERENCES tenants(id),
    user_id    BIGINT      NOT NULL REFERENCES users(id),
    name       VARCHAR(120) NOT NULL,
    specialty  VARCHAR(60),
    is_active  BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE addresses (
    id          BIGSERIAL PRIMARY KEY,
    line1       VARCHAR(200) NOT NULL,
    city        VARCHAR(80)  NOT NULL,
    state       CHAR(2)      NOT NULL,
    zip         VARCHAR(10),
    country     CHAR(2)      NOT NULL DEFAULT 'US',
    lat         DECIMAL(10,7),
    lng         DECIMAL(10,7)
);

CREATE TABLE customers (
    id          BIGSERIAL PRIMARY KEY,
    tenant_id   BIGINT      NOT NULL REFERENCES tenants(id),
    full_name   VARCHAR(120) NOT NULL,
    email       VARCHAR(200),
    phone       VARCHAR(20),
    address_id  BIGINT      REFERENCES addresses(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE jobs (
    id             BIGSERIAL PRIMARY KEY,
    tenant_id      BIGINT      NOT NULL REFERENCES tenants(id),
    technician_id  BIGINT      NOT NULL REFERENCES technicians(id),
    customer_id    BIGINT      NOT NULL REFERENCES customers(id),
    job_type       VARCHAR(60) NOT NULL,
    status         VARCHAR(30) NOT NULL DEFAULT 'SCHEDULED'
                               CHECK (status IN ('SCHEDULED','IN_PROGRESS','COMPLETED','CANCELLED')),
    scheduled_at   TIMESTAMPTZ NOT NULL,
    completed_at   TIMESTAMPTZ,
    notes          TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ──────────────────────────────────────────────────────────────
--  Loan Processing (NexgenValuations-style)
-- ──────────────────────────────────────────────────────────────
CREATE TABLE properties (
    id               BIGSERIAL PRIMARY KEY,
    tenant_id        BIGINT         NOT NULL REFERENCES tenants(id),
    address          VARCHAR(300)   NOT NULL,
    city             VARCHAR(80),
    state            CHAR(2),
    estimated_value  NUMERIC(15,2),
    property_type    VARCHAR(60),
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

CREATE TABLE loans (
    id            BIGSERIAL PRIMARY KEY,
    tenant_id     BIGINT         NOT NULL REFERENCES tenants(id),
    property_id   BIGINT         NOT NULL REFERENCES properties(id),
    officer_id    BIGINT         NOT NULL REFERENCES users(id),
    analyst_id    BIGINT         REFERENCES users(id),
    manager_id    BIGINT         REFERENCES users(id),
    loan_amount   NUMERIC(15,2)  NOT NULL,
    status        VARCHAR(30)    NOT NULL DEFAULT 'DRAFT'
                                 CHECK (status IN ('DRAFT','SUBMITTED','REVIEW','APPROVED','REJECTED','DISBURSED')),
    interest_rate DECIMAL(5,3),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

-- =============================================================
--  INDEXES — demonstrating the optimization patterns
-- =============================================================

-- Users
CREATE INDEX idx_users_tenant_email    ON users(tenant_id, email);
CREATE INDEX idx_users_tenant_role     ON users(tenant_id, role) WHERE is_active = TRUE;

-- Orders — composite tenant-first (multi-tenant pattern)
CREATE INDEX idx_orders_tenant_status  ON orders(tenant_id, status);
CREATE INDEX idx_orders_tenant_date    ON orders(tenant_id, created_at DESC);
CREATE INDEX idx_orders_user_id        ON orders(user_id);

-- Products — trigram index for name search
CREATE INDEX idx_products_name_trgm    ON products USING gin(name gin_trgm_ops);
CREATE INDEX idx_products_fts          ON products USING gin(ts_name);
CREATE INDEX idx_products_tenant_cat   ON products(tenant_id, category_id);
CREATE INDEX idx_products_status       ON products(tenant_id, status) WHERE status = 'ACTIVE';

-- Jobs — dispatcher date range query (partial index excludes CANCELLED)
CREATE INDEX idx_jobs_tenant_scheduled ON jobs(tenant_id, scheduled_at, status)
    WHERE status != 'CANCELLED';
CREATE INDEX idx_jobs_technician       ON jobs(technician_id, scheduled_at);

-- Loans — multi-tenant, status-filtered
CREATE INDEX idx_loans_tenant_status   ON loans(tenant_id, status);
CREATE INDEX idx_loans_property        ON loans(property_id);
CREATE INDEX idx_loans_officer         ON loans(officer_id);

-- =============================================================
--  SEED DATA — enough rows to make EXPLAIN interesting
-- =============================================================

INSERT INTO tenants (name, slug, plan) VALUES
    ('ServiceGee HVAC',      'servicegee',   'enterprise'),
    ('NexgenValuations',     'nexgenv',      'pro'),
    ('UTLP Learning',        'utlp',         'free');

-- Users for tenant 1
INSERT INTO users (tenant_id, email, full_name, role) VALUES
    (1, 'admin@servicegee.com',     'Admin User',       'admin'),
    (1, 'dispatch@servicegee.com',  'Dispatcher Dan',   'dispatcher'),
    (1, 'tech1@servicegee.com',     'Alice Technician', 'technician'),
    (1, 'tech2@servicegee.com',     'Bob Technician',   'technician');

-- Technicians
INSERT INTO technicians (tenant_id, user_id, name, specialty) VALUES
    (1, 3, 'Alice Technician', 'HVAC Installation'),
    (1, 4, 'Bob Technician',   'Refrigeration');

-- Addresses
INSERT INTO addresses (line1, city, state, zip) VALUES
    ('123 Main St',    'Houston',  'TX', '77001'),
    ('456 Oak Ave',    'Dallas',   'TX', '75201'),
    ('789 Pine Blvd',  'Austin',   'TX', '73301');

-- Customers
INSERT INTO customers (tenant_id, full_name, email, address_id) VALUES
    (1, 'John Smith',   'john@example.com', 1),
    (1, 'Jane Doe',     'jane@example.com', 2),
    (1, 'Bob Johnson',  'bob@example.com',  3);

-- Jobs (range from 2024)
INSERT INTO jobs (tenant_id, technician_id, customer_id, job_type, status, scheduled_at) VALUES
    (1, 1, 1, 'AC Installation',  'COMPLETED',   '2024-01-15 09:00:00+00'),
    (1, 2, 2, 'Heating Repair',   'COMPLETED',   '2024-02-10 11:00:00+00'),
    (1, 1, 3, 'Maintenance',      'SCHEDULED',   '2024-03-20 14:00:00+00'),
    (1, 2, 1, 'Emergency Repair', 'IN_PROGRESS', '2024-03-25 08:00:00+00');

-- Categories and Products
INSERT INTO categories (tenant_id, name, slug) VALUES
    (1, 'HVAC Units',    'hvac-units'),
    (1, 'Filters',       'filters'),
    (1, 'Thermostats',   'thermostats');

INSERT INTO products (tenant_id, category_id, name, price, stock_qty, status) VALUES
    (1, 1, 'Wireless Smart HVAC Controller 3000', 299.99, 50,  'ACTIVE'),
    (1, 1, 'Commercial HVAC Unit 5-Ton',          1899.00, 10, 'ACTIVE'),
    (1, 2, 'HEPA Filter 16x25x1',                24.99, 200,  'ACTIVE'),
    (1, 3, 'Nest Learning Thermostat',            249.99, 75,  'ACTIVE'),
    (1, 3, 'Honeywell Wireless T6 Pro',           89.99, 120,  'ACTIVE');

-- Orders
INSERT INTO orders (tenant_id, user_id, status, total_amount) VALUES
    (1, 1, 'COMPLETED',   299.99),
    (1, 1, 'PENDING',    1899.00),
    (1, 2, 'PROCESSING',   74.97),
    (1, 3, 'CANCELLED',   249.99);

-- NexgenValuations data
INSERT INTO users (tenant_id, email, full_name, role) VALUES
    (2, 'officer1@nexgenv.com', 'Field Officer A',  'officer'),
    (2, 'analyst1@nexgenv.com', 'Analyst B',        'analyst'),
    (2, 'manager1@nexgenv.com', 'Manager C',        'manager');

INSERT INTO properties (tenant_id, address, city, state, estimated_value, property_type) VALUES
    (2, '10 Elm Street',    'Mumbai',    'MH', 5000000.00, 'Residential'),
    (2, '22 Park Avenue',   'Bangalore', 'KA', 8500000.00, 'Commercial'),
    (2, '5 Sunset Drive',   'Chennai',   'TN', 3200000.00, 'Residential');

INSERT INTO loans (tenant_id, property_id, officer_id, analyst_id, manager_id, loan_amount, status) VALUES
    (2, 1, 5, 6, 7, 4000000.00, 'REVIEW'),
    (2, 2, 5, 6, 7, 7000000.00, 'APPROVED'),
    (2, 3, 5, null, null, 2500000.00, 'SUBMITTED');

-- =============================================================
--  ANALYZE (update table statistics so EXPLAIN costs are real)
-- =============================================================
ANALYZE tenants, users, orders, products, categories, jobs, technicians,
        customers, addresses, loans, properties;

-- =============================================================
--  USEFUL QUERIES TO TEST WITH QueryLens:
--
--  1. SELECT o.id, o.status, u.email
--     FROM orders o JOIN users u ON o.user_id = u.id
--     WHERE o.status = 'PENDING';
--
--  2. SELECT * FROM products WHERE name LIKE '%wireless%';
--
--  3. SELECT tenant_id, COUNT(*), SUM(total_amount) FROM orders
--     GROUP BY tenant_id ORDER BY 2 DESC;
--
--  4. SELECT l.id, l.loan_amount, p.address, u.full_name
--     FROM loans l JOIN properties p ON l.property_id = p.id
--     JOIN users u ON l.officer_id = u.id WHERE l.tenant_id = 2;
-- =============================================================
