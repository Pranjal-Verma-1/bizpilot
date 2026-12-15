import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import {
  api,
  ApiClientError,
  type ProductStatus,
  type SupplierDetailResponse,
  type SupplierSummaryItem,
} from '../api/client';

interface SuppliersSectionProps {
  workspaceId: string;
  readOnlyDemo?: boolean;
  initialSupplierId?: string | null;
  onSupplierOpened?: () => void;
  onOpenInventoryProduct: (productId: string, sku: string) => void;
  onSuppliersChanged?: () => void;
  onSessionExpired: () => void;
}

function formatInr(amount: number): string {
  const hasFraction = Math.round(amount * 100) % 100 !== 0;
  return `₹${amount.toLocaleString('en-IN', {
    minimumFractionDigits: hasFraction ? 2 : 0,
    maximumFractionDigits: 2,
  })}`;
}

function statusBadgeLabel(status: ProductStatus): string {
  switch (status) {
    case 'OUT_OF_STOCK':
      return 'Out of stock';
    case 'LOW_STOCK':
      return 'Low stock';
    default:
      return 'In stock';
  }
}

function statusBadgeClass(status: ProductStatus): string {
  switch (status) {
    case 'OUT_OF_STOCK':
      return 'status-pill status-pill--danger';
    case 'LOW_STOCK':
      return 'status-pill status-pill--warn';
    default:
      return 'status-pill status-pill--ok';
  }
}

export function SuppliersSection({
  workspaceId,
  readOnlyDemo = false,
  initialSupplierId,
  onSupplierOpened,
  onOpenInventoryProduct,
  onSuppliersChanged,
  onSessionExpired,
}: SuppliersSectionProps) {
  const [suppliers, setSuppliers] = useState<SupplierSummaryItem[]>([]);
  const [searchQuery, setSearchQuery] = useState('');
  const [debouncedQuery, setDebouncedQuery] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [selectedSupplierId, setSelectedSupplierId] = useState<string | null>(
    initialSupplierId ?? null,
  );
  const [detail, setDetail] = useState<SupplierDetailResponse | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState<string | null>(null);

  const [modalOpen, setModalOpen] = useState(false);
  const [editingSupplier, setEditingSupplier] = useState<SupplierSummaryItem | null>(null);
  const [nameInput, setNameInput] = useState('');
  const [contactInput, setContactInput] = useState('');
  const [phoneInput, setPhoneInput] = useState('');
  const [notesInput, setNotesInput] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const modalTitleId = useId();
  const nameFieldRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedQuery(searchQuery.trim());
    }, 180);
    return () => window.clearTimeout(timer);
  }, [searchQuery]);

  const loadSuppliers = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await api.listSuppliers(workspaceId, debouncedQuery || undefined);
      setSuppliers(list);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
        return;
      }
      setError(err instanceof Error ? err.message : 'Failed to load suppliers.');
    } finally {
      setLoading(false);
    }
  }, [workspaceId, debouncedQuery, onSessionExpired]);

  const loadSupplierDetail = useCallback(
    async (supplierId: string) => {
      setDetailLoading(true);
      setDetailError(null);
      try {
        const res = await api.getSupplierDetail(workspaceId, supplierId);
        setDetail(res);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 401) {
          onSessionExpired();
          return;
        }
        setDetailError(err instanceof Error ? err.message : 'Failed to load supplier details.');
      } finally {
        setDetailLoading(false);
      }
    },
    [workspaceId, onSessionExpired],
  );

  useEffect(() => {
    void loadSuppliers();
  }, [loadSuppliers]);

  useEffect(() => {
    if (!initialSupplierId) return;
    setSelectedSupplierId(initialSupplierId);
    onSupplierOpened?.();
  }, [initialSupplierId, onSupplierOpened]);

  useEffect(() => {
    if (!selectedSupplierId) {
      setDetail(null);
      return;
    }
    void loadSupplierDetail(selectedSupplierId);
  }, [selectedSupplierId, loadSupplierDetail]);

  useEffect(() => {
    if (modalOpen) {
      window.setTimeout(() => nameFieldRef.current?.focus(), 20);
    }
  }, [modalOpen]);

  const openCreateModal = () => {
    if (readOnlyDemo) return;
    setEditingSupplier(null);
    setNameInput('');
    setContactInput('');
    setPhoneInput('');
    setNotesInput('');
    setFormError(null);
    setModalOpen(true);
  };

  const openEditModal = (supplier: SupplierSummaryItem | SupplierDetailResponse) => {
    if (readOnlyDemo) return;
    setEditingSupplier({
      id: supplier.id,
      name: supplier.name,
      contactPerson: supplier.contactPerson,
      phone: supplier.phone,
      notes: supplier.notes,
      linkedProductsCount:
        'linkedProductsCount' in supplier
          ? supplier.linkedProductsCount
          : supplier.linkedProducts.length,
      createdAt: supplier.createdAt,
      updatedAt: supplier.updatedAt,
    });
    setNameInput(supplier.name);
    setContactInput(supplier.contactPerson ?? '');
    setPhoneInput(supplier.phone ?? '');
    setNotesInput(supplier.notes ?? '');
    setFormError(null);
    setModalOpen(true);
  };

  const handleSaveSupplier = async (e: FormEvent) => {
    e.preventDefault();
    if (saving) return;
    const trimmedName = nameInput.trim();
    if (!trimmedName) {
      setFormError('Supplier name is required.');
      return;
    }
    setSaving(true);
    setFormError(null);
    try {
      const payload = {
        name: trimmedName,
        contactPerson: contactInput.trim() || null,
        phone: phoneInput.trim() || null,
        notes: notesInput.trim() || null,
      };
      let saved: SupplierSummaryItem;
      if (editingSupplier) {
        saved = await api.updateSupplier(workspaceId, editingSupplier.id, payload);
      } else {
        saved = await api.createSupplier(workspaceId, payload);
      }
      setModalOpen(false);
      setSelectedSupplierId(saved.id);
      await loadSuppliers();
      await loadSupplierDetail(saved.id);
      onSuppliersChanged?.();
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
        return;
      }
      setFormError(err instanceof Error ? err.message : 'Unable to save supplier.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <section className="suppliers-panel" aria-label="Suppliers directory">
      <div className="inv-toolbar">
        <div className="inv-search-wrap">
          <label htmlFor="supplier-search-input" className="sr-only">
            Search suppliers by name, contact person, or phone
          </label>
          <input
            id="supplier-search-input"
            type="search"
            className="inv-search-input"
            placeholder="Search supplier name, contact person, or phone…"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
          />
        </div>
        <button
          type="button"
          className="btn-primary"
          onClick={openCreateModal}
          disabled={readOnlyDemo}
          title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
        >
          Add supplier
        </button>
      </div>

      {error && (
        <div className="form-alert" role="alert">
          {error}
        </div>
      )}

      <div className="suppliers-layout">
        <div className="suppliers-list-col">
          {loading ? (
            <p className="inv-empty">Loading suppliers…</p>
          ) : suppliers.length === 0 ? (
            <div className="inv-empty-card">
              <p className="inv-empty-title">
                {debouncedQuery ? 'No suppliers match your search' : 'No suppliers added yet'}
              </p>
              <p className="inv-empty-sub">
                {debouncedQuery
                  ? 'Try searching by a different supplier name, contact person, or phone number.'
                  : 'Add your vendors and wholesalers so you can link them to products and reorder reviews.'}
              </p>
              {!debouncedQuery && (
                <button type="button" className="btn-primary" onClick={openCreateModal}>
                  Add first supplier
                </button>
              )}
            </div>
          ) : (
            <ul className="suppliers-list">
              {suppliers.map((s) => {
                const isSelected = s.id === selectedSupplierId;
                return (
                  <li key={s.id}>
                    <button
                      type="button"
                      className={`supplier-card${isSelected ? ' supplier-card--active' : ''}`}
                      onClick={() => setSelectedSupplierId(s.id)}
                    >
                      <div className="supplier-card-top">
                        <span className="supplier-card-name">{s.name}</span>
                        <span className="supplier-linked-pill tabular">
                          {s.linkedProductsCount}{' '}
                          {s.linkedProductsCount === 1 ? 'product' : 'products'}
                        </span>
                      </div>
                      <div className="supplier-card-meta">
                        {s.contactPerson && <span>Contact: {s.contactPerson}</span>}
                        {s.phone && <span className="tabular">Phone: {s.phone}</span>}
                        {!s.contactPerson && !s.phone && (
                          <span className="muted">No contact info added</span>
                        )}
                      </div>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </div>

        <div className="supplier-detail-col">
          {!selectedSupplierId ? (
            <div className="supplier-detail-empty">
              <p>Select a supplier to view contact details and linked products.</p>
            </div>
          ) : detailLoading ? (
            <div className="supplier-detail-empty">
              <p>Loading supplier details…</p>
            </div>
          ) : detailError ? (
            <div className="form-alert" role="alert">
              {detailError}
            </div>
          ) : detail ? (
            <div className="supplier-detail-panel">
              <div className="supplier-detail-head">
                <div>
                  <h2 className="supplier-detail-title">{detail.name}</h2>
                  <p className="supplier-detail-sub">
                    {detail.linkedProducts.length}{' '}
                    {detail.linkedProducts.length === 1 ? 'linked product' : 'linked products'}
                  </p>
                </div>
                <button
                  type="button"
                  className="inv-action-btn"
                  onClick={() => openEditModal(detail)}
                  disabled={readOnlyDemo}
                  title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
                >
                  Edit supplier
                </button>
              </div>

              <dl className="supplier-contact-grid">
                <div>
                  <dt>Contact person</dt>
                  <dd>{detail.contactPerson || '—'}</dd>
                </div>
                <div>
                  <dt>Phone</dt>
                  <dd className="tabular">{detail.phone || '—'}</dd>
                </div>
                <div className="supplier-notes-row">
                  <dt>Notes</dt>
                  <dd>{detail.notes || '—'}</dd>
                </div>
              </dl>

              <div className="supplier-products-section">
                <h3>Linked products</h3>
                {detail.linkedProducts.length === 0 ? (
                  <p className="inv-empty">
                    No products are linked to this supplier yet. Assign it from Inventory when adding
                    or editing a product.
                  </p>
                ) : (
                  <ul className="supplier-products-list">
                    {detail.linkedProducts.map((prod) => (
                      <li key={prod.id} className="supplier-product-row">
                        <div className="supplier-product-info">
                          <div className="supplier-product-title">
                            <strong>{prod.name}</strong>
                            <span className="sku-chip">{prod.sku}</span>
                            <span className={statusBadgeClass(prod.status)}>
                              {statusBadgeLabel(prod.status)}
                            </span>
                          </div>
                          <span className="sales-picker-meta tabular">
                            {formatInr(prod.sellingPrice)} &middot; On hand:{' '}
                            <strong>{prod.stockOnHand}</strong> &middot; Threshold:{' '}
                            <strong>{prod.lowStockThreshold}</strong>
                          </span>
                        </div>
                        <button
                          type="button"
                          className="inv-action-btn"
                          onClick={() => onOpenInventoryProduct(prod.id, prod.sku)}
                        >
                          Open in Inventory
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>
          ) : null}
        </div>
      </div>

      {modalOpen && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby={modalTitleId}
        >
          <div className="modal-card">
            <div className="modal-header">
              <h2 id={modalTitleId}>{editingSupplier ? 'Edit supplier' : 'Add supplier'}</h2>
              <button
                type="button"
                className="modal-close"
                aria-label="Close supplier modal"
                disabled={saving}
                onClick={() => setModalOpen(false)}
              >
                ×
              </button>
            </div>
            <form onSubmit={handleSaveSupplier} className="modal-form">
              {formError && (
                <div className="form-alert" role="alert">
                  {formError}
                </div>
              )}
              <label className="field-label">
                <span>Supplier name *</span>
                <input
                  ref={nameFieldRef}
                  type="text"
                  required
                  maxLength={140}
                  value={nameInput}
                  onChange={(e) => setNameInput(e.target.value)}
                  placeholder="e.g. Shree Stationery"
                />
              </label>
              <label className="field-label">
                <span>Contact person</span>
                <input
                  type="text"
                  maxLength={140}
                  value={contactInput}
                  onChange={(e) => setContactInput(e.target.value)}
                  placeholder="Optional"
                />
              </label>
              <label className="field-label">
                <span>Phone</span>
                <input
                  type="text"
                  maxLength={32}
                  value={phoneInput}
                  onChange={(e) => setPhoneInput(e.target.value)}
                  placeholder="Optional"
                />
              </label>
              <label className="field-label">
                <span>Notes</span>
                <textarea
                  rows={3}
                  maxLength={400}
                  value={notesInput}
                  onChange={(e) => setNotesInput(e.target.value)}
                  placeholder="Delivery days, GSTIN, payment terms…"
                />
              </label>
              <div className="modal-actions">
                <button
                  type="button"
                  className="btn-secondary"
                  onClick={() => setModalOpen(false)}
                  disabled={saving}
                >
                  Cancel
                </button>
                <button type="submit" className="btn-primary" disabled={saving}>
                  {saving ? 'Saving…' : editingSupplier ? 'Save changes' : 'Save supplier'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </section>
  );
}
