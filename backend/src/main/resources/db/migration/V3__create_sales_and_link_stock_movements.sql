CREATE SEQUENCE sale_reference_seq START WITH 1001 INCREMENT BY 1;

CREATE TABLE sales (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    request_id VARCHAR(120) NOT NULL,
    sale_reference VARCHAR(40) NOT NULL,
    total_amount NUMERIC(12, 2) NOT NULL,
    amount_paid NUMERIC(12, 2) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_sales_total_non_negative CHECK (total_amount >= 0),
    CONSTRAINT chk_sales_paid_non_negative CHECK (amount_paid >= 0),
    CONSTRAINT uq_sales_workspace_request UNIQUE (workspace_id, request_id),
    CONSTRAINT uq_sales_workspace_reference UNIQUE (workspace_id, sale_reference)
);

CREATE INDEX idx_sales_workspace_created
    ON sales (workspace_id, created_at DESC);

CREATE TABLE sale_lines (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    sale_id UUID NOT NULL REFERENCES sales (id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products (id),
    product_name VARCHAR(160) NOT NULL,
    sku VARCHAR(64) NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL,
    quantity INTEGER NOT NULL,
    line_total NUMERIC(12, 2) NOT NULL,
    line_order INTEGER NOT NULL,
    CONSTRAINT chk_sale_lines_price_non_negative CHECK (unit_price >= 0),
    CONSTRAINT chk_sale_lines_qty_positive CHECK (quantity > 0),
    CONSTRAINT chk_sale_lines_total_non_negative CHECK (line_total >= 0)
);

CREATE INDEX idx_sale_lines_sale_id
    ON sale_lines (sale_id, line_order);

ALTER TABLE stock_movements
    ADD COLUMN sale_id UUID REFERENCES sales (id) ON DELETE SET NULL;

ALTER TABLE stock_movements
    DROP CONSTRAINT chk_stock_movements_type;

ALTER TABLE stock_movements
    DROP CONSTRAINT chk_stock_movements_delta;

ALTER TABLE stock_movements
    ADD CONSTRAINT chk_stock_movements_type
        CHECK (movement_type IN ('OPENING_STOCK', 'ADJUSTMENT', 'SALE'));

ALTER TABLE stock_movements
    ADD CONSTRAINT chk_stock_movements_delta CHECK (
        (movement_type = 'OPENING_STOCK' AND quantity_delta >= 0)
        OR (movement_type = 'ADJUSTMENT' AND quantity_delta <> 0)
        OR (movement_type = 'SALE' AND quantity_delta < 0)
    );

ALTER TABLE stock_movements
    ADD CONSTRAINT chk_stock_movements_sale_link CHECK (
        (movement_type = 'SALE' AND sale_id IS NOT NULL)
        OR (movement_type <> 'SALE')
    );

CREATE INDEX idx_stock_movements_sale_id
    ON stock_movements (sale_id);
