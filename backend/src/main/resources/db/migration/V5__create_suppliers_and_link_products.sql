CREATE TABLE suppliers (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name VARCHAR(140) NOT NULL,
    contact_person VARCHAR(140),
    phone VARCHAR(32),
    notes VARCHAR(400),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_suppliers_workspace_id UNIQUE (workspace_id, id)
);

CREATE INDEX idx_suppliers_workspace_name
    ON suppliers (workspace_id, LOWER(name));

ALTER TABLE products
    ADD COLUMN preferred_supplier_id UUID,
    ADD CONSTRAINT fk_products_preferred_supplier_workspace
        FOREIGN KEY (workspace_id, preferred_supplier_id)
        REFERENCES suppliers (workspace_id, id)
        DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX idx_products_workspace_supplier
    ON products (workspace_id, preferred_supplier_id);
