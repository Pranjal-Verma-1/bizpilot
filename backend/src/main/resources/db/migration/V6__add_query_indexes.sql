CREATE INDEX IF NOT EXISTS idx_sale_payments_workspace_type_paid_at
    ON sale_payments (workspace_id, payment_type, paid_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_stock_movements_workspace_type_created
    ON stock_movements (workspace_id, movement_type, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_sales_workspace_open_balance
    ON sales (workspace_id, due_date)
    WHERE balance_due > 0;
