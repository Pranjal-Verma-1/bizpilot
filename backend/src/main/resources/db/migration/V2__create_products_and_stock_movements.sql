CREATE TABLE products (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name VARCHAR(160) NOT NULL,
    sku VARCHAR(64) NOT NULL,
    selling_price NUMERIC(12, 2) NOT NULL,
    stock_on_hand INTEGER NOT NULL,
    low_stock_threshold INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_products_price_non_negative CHECK (selling_price >= 0),
    CONSTRAINT chk_products_stock_non_negative CHECK (stock_on_hand >= 0),
    CONSTRAINT chk_products_threshold_non_negative CHECK (low_stock_threshold >= 0)
);

CREATE UNIQUE INDEX uq_products_workspace_sku_ci
    ON products (workspace_id, LOWER(TRIM(sku)));

CREATE INDEX idx_products_workspace_id ON products (workspace_id);

CREATE TABLE stock_movements (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    movement_type VARCHAR(32) NOT NULL,
    quantity_delta INTEGER NOT NULL,
    balance_before INTEGER NOT NULL,
    balance_after INTEGER NOT NULL,
    reason VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_stock_movements_type CHECK (movement_type IN ('OPENING_STOCK', 'ADJUSTMENT')),
    CONSTRAINT chk_stock_movements_delta CHECK (
        (movement_type = 'OPENING_STOCK' AND quantity_delta >= 0)
        OR (movement_type = 'ADJUSTMENT' AND quantity_delta <> 0)
    ),
    CONSTRAINT chk_stock_movements_balances CHECK (balance_before >= 0 AND balance_after >= 0)
);

CREATE INDEX idx_stock_movements_product_created
    ON stock_movements (workspace_id, product_id, created_at DESC);
