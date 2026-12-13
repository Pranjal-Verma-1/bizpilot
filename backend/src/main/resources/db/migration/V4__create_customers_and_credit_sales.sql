CREATE TABLE customers (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name VARCHAR(140) NOT NULL,
    phone VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_customers_workspace_id UNIQUE (workspace_id, id)
);

CREATE INDEX idx_customers_workspace_name
    ON customers (workspace_id, LOWER(name));

ALTER TABLE sales
    ADD COLUMN customer_id UUID,
    ADD COLUMN due_date DATE,
    ADD COLUMN initial_paid_amount NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    ADD COLUMN balance_due NUMERIC(12, 2) NOT NULL DEFAULT 0.00;

UPDATE sales
SET initial_paid_amount = amount_paid,
    balance_due = total_amount - amount_paid;

ALTER TABLE sales
    ADD CONSTRAINT uq_sales_workspace_id UNIQUE (workspace_id, id),
    ADD CONSTRAINT fk_sales_customer_workspace
        FOREIGN KEY (workspace_id, customer_id)
        REFERENCES customers (workspace_id, id)
        DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT chk_sales_paid_within_total
        CHECK (amount_paid >= 0 AND amount_paid <= total_amount),
    ADD CONSTRAINT chk_sales_initial_paid_valid
        CHECK (initial_paid_amount >= 0 AND initial_paid_amount <= amount_paid),
    ADD CONSTRAINT chk_sales_balance_consistent
        CHECK (balance_due >= 0 AND balance_due = total_amount - amount_paid),
    ADD CONSTRAINT chk_sales_credit_requires_customer
        CHECK (balance_due = 0 OR customer_id IS NOT NULL);

CREATE INDEX idx_sales_workspace_customer
    ON sales (workspace_id, customer_id, created_at DESC);

CREATE TABLE sale_payments (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    sale_id UUID NOT NULL,
    customer_id UUID,
    request_id VARCHAR(160) NOT NULL,
    payment_type VARCHAR(20) NOT NULL,
    amount NUMERIC(12, 2) NOT NULL,
    paid_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_sale_payments_type CHECK (payment_type IN ('AT_SALE', 'LATER_PAYMENT')),
    CONSTRAINT chk_sale_payments_amount_positive CHECK (amount > 0),
    CONSTRAINT uq_sale_payments_workspace_request UNIQUE (workspace_id, request_id),
    CONSTRAINT fk_sale_payments_sale_workspace
        FOREIGN KEY (workspace_id, sale_id)
        REFERENCES sales (workspace_id, id)
        ON DELETE CASCADE,
    CONSTRAINT fk_sale_payments_customer_workspace
        FOREIGN KEY (workspace_id, customer_id)
        REFERENCES customers (workspace_id, id)
        DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX idx_sale_payments_sale_paid_at
    ON sale_payments (sale_id, paid_at ASC);

CREATE INDEX idx_sale_payments_workspace_customer
    ON sale_payments (workspace_id, customer_id, paid_at DESC);

INSERT INTO sale_payments (
    id,
    workspace_id,
    sale_id,
    customer_id,
    request_id,
    payment_type,
    amount,
    paid_at
)
SELECT
    gen_random_uuid(),
    s.workspace_id,
    s.id,
    NULL,
    'v3-initial-' || s.id::text,
    'AT_SALE',
    s.amount_paid,
    s.created_at
FROM sales s
WHERE s.amount_paid > 0;
