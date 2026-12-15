export const DEMO_WORKSPACE_ID = '00000000-0000-0000-0000-00000000de10';

export function isDemoWorkspace(workspaceId: string): boolean {
  return workspaceId === DEMO_WORKSPACE_ID;
}

function demoReadOnlyRejection(): Promise<never> {
  return Promise.reject(
    new ApiClientError(
      403,
      'DEMO_READ_ONLY',
      'Demo mode is read-only. Create your own workspace to save changes.',
    ),
  );
}

export interface UserSummary {
  id: string;
  fullName: string;
  email: string;
}

export interface WorkspaceSummary {
  id: string;
  businessName: string;
  createdAt: string;
}

export interface WorkspaceDetail {
  id: string;
  businessName: string;
  ownerName: string;
  ownerEmail: string;
  itemsTracked: number;
  createdAt: string;
}

export type ProductStatus = 'OUT_OF_STOCK' | 'LOW_STOCK' | 'IN_STOCK';

export interface ProductItem {
  id: string;
  name: string;
  sku: string;
  sellingPrice: number;
  stockOnHand: number;
  lowStockThreshold: number;
  status: ProductStatus;
  preferredSupplierId: string | null;
  preferredSupplierName: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface SupplierSummaryItem {
  id: string;
  name: string;
  contactPerson: string | null;
  phone: string | null;
  notes: string | null;
  linkedProductsCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface SupplierLinkedProductItem {
  id: string;
  name: string;
  sku: string;
  sellingPrice: number;
  stockOnHand: number;
  lowStockThreshold: number;
  status: ProductStatus;
}

export interface SupplierDetailResponse {
  id: string;
  name: string;
  contactPerson: string | null;
  phone: string | null;
  notes: string | null;
  linkedProducts: SupplierLinkedProductItem[];
  createdAt: string;
  updatedAt: string;
}

export interface InventoryListResponse {
  totalProducts: number;
  needsAttentionCount: number;
  products: ProductItem[];
}

export interface StockMovementItem {
  id: string;
  movementType: 'OPENING_STOCK' | 'ADJUSTMENT' | 'SALE';
  saleId: string | null;
  quantityDelta: number;
  balanceBefore: number;
  balanceAfter: number;
  reason: string;
  createdAt: string;
}

export interface AdjustStockResponse {
  product: ProductItem;
  movement: StockMovementItem;
}

export interface ConfirmSaleLineRequest {
  productId: string;
  quantity: number;
  expectedUnitPrice?: number;
}

export interface ConfirmSaleRequest {
  requestId: string;
  items: ConfirmSaleLineRequest[];
  customerId?: string | null;
  amountReceived?: number | null;
  dueDate?: string | null;
}

export interface SaleLineResponse {
  id: string;
  productId: string;
  productName: string;
  sku: string;
  unitPrice: number;
  quantity: number;
  lineTotal: number;
}

export interface SalePaymentItem {
  id: string;
  requestId: string;
  paymentType: 'AT_SALE' | 'LATER_PAYMENT';
  amount: number;
  paidAt: string;
}

export interface SaleReceiptResponse {
  id: string;
  saleReference: string;
  requestId: string;
  customerId: string | null;
  customerName: string | null;
  customerPhone: string | null;
  totalAmount: number;
  initialPaidAmount: number;
  amountPaid: number;
  balanceDue: number;
  dueDate: string | null;
  overdue: boolean;
  businessDate: string;
  createdAt: string;
  lines: SaleLineResponse[];
  laterPayments: SalePaymentItem[];
}

export interface SaleSummaryResponse {
  id: string;
  saleReference: string;
  customerId: string | null;
  customerName: string | null;
  totalAmount: number;
  initialPaidAmount: number;
  amountPaid: number;
  balanceDue: number;
  dueDate: string | null;
  overdue: boolean;
  lineCount: number;
  totalUnits: number;
  createdAt: string;
}

export interface CustomerSummaryItem {
  id: string;
  name: string;
  phone: string | null;
  totalOutstanding: number;
  overdueAmount: number;
  openReceiptsCount: number;
  overdueReceiptsCount: number;
  businessDate: string;
  createdAt: string;
  updatedAt: string;
}

export interface CustomerReceiptSummary {
  saleId: string;
  saleReference: string;
  totalAmount: number;
  initialPaidAmount: number;
  amountPaid: number;
  balanceDue: number;
  dueDate: string | null;
  overdue: boolean;
  createdAt: string;
}

export interface CustomerDetailResponse {
  id: string;
  name: string;
  phone: string | null;
  businessDate: string;
  totalOutstanding: number;
  overdueAmount: number;
  openReceipts: CustomerReceiptSummary[];
  settledReceipts: CustomerReceiptSummary[];
}

export interface LowStockProductItem {
  productId: string;
  name: string;
  sku: string;
  stockOnHand: number;
  lowStockThreshold: number;
  status: ProductStatus;
}

export interface OverdueReceiptItem {
  saleId: string;
  saleReference: string;
  customerId: string | null;
  customerName: string | null;
  balanceDue: number;
  dueDate: string;
}

export type AssistantOperation =
  | 'TODAY_SALES_AND_COLLECTIONS'
  | 'REORDER_STOCK_REVIEW'
  | 'OVERDUE_CUSTOMERS'
  | 'OUTSTANDING_CUSTOMERS'
  | 'TOP_SELLING_PRODUCTS'
  | 'UNSUPPORTED';

export type AssistantLanguage = 'ENGLISH' | 'HINGLISH';

export interface AskAssistantRequest {
  question?: string | null;
  operation?: AssistantOperation | null;
  language?: AssistantLanguage | null;
}

export interface SupportedQuestionExample {
  operation: AssistantOperation;
  hinglishPrompt: string;
  englishPrompt: string;
}

export interface TodaySalesData {
  businessDate: string;
  salesTodayAmount: number;
  salesTodayCount: number;
  paymentsReceivedToday: number;
}

export interface ReorderProductItem {
  productId: string;
  name: string;
  sku: string;
  stockOnHand: number;
  lowStockThreshold: number;
  status: ProductStatus;
  unitsSoldLast7Days: number;
  preferredSupplierId: string | null;
  preferredSupplierName: string | null;
  advisoryNote: string;
}

export interface ReorderReviewData {
  startDate: string;
  endDate: string;
  anySalesInPeriod: boolean;
  totalProducts: number;
  totalFlaggedProducts: number;
  displayedCount: number;
  products: ReorderProductItem[];
}

export interface OverdueCustomerReceipt {
  saleId: string;
  saleReference: string;
  balanceDue: number;
  dueDate: string;
}

export interface OverdueCustomerGroup {
  customerId: string;
  customerName: string;
  customerPhone: string | null;
  overdueTotal: number;
  totalReceiptsForCustomer: number;
  displayedReceiptsForCustomer: number;
  oldestDueDate: string;
  receipts: OverdueCustomerReceipt[];
}

export interface OverdueCustomersData {
  businessDate: string;
  totalOverdueAmount: number;
  totalOverdueCustomers: number;
  displayedOverdueCustomers: number;
  totalOverdueReceipts: number;
  displayedOverdueReceipts: number;
  customers: OverdueCustomerGroup[];
}

export interface OutstandingCustomerReceipt {
  saleId: string;
  saleReference: string;
  balanceDue: number;
  dueDate: string | null;
  overdue: boolean;
  dueToday: boolean;
}

export interface OutstandingCustomerGroup {
  customerId: string;
  customerName: string;
  customerPhone: string | null;
  totalOutstanding: number;
  overdueAmount: number;
  totalReceiptsForCustomer: number;
  displayedReceiptsForCustomer: number;
  oldestDueDate: string | null;
  receipts: OutstandingCustomerReceipt[];
}

export interface OutstandingCustomersData {
  businessDate: string;
  totalOutstandingAmount: number;
  totalOverdueAmount: number;
  totalOutstandingCustomers: number;
  displayedOutstandingCustomers: number;
  totalOutstandingReceipts: number;
  displayedOutstandingReceipts: number;
  customers: OutstandingCustomerGroup[];
}

export interface TopSellingProductItem {
  productId: string;
  name: string;
  sku: string;
  unitsSold: number;
  salesValue: number;
  rank: number;
  tied: boolean;
}

export interface TopSellingProductsData {
  startDate: string;
  endDate: string;
  totalProductsSold: number;
  displayedCount: number;
  anyTies: boolean;
  products: TopSellingProductItem[];
}

export interface AskAssistantResponse {
  status: 'ANSWERED' | 'UNSUPPORTED';
  operation: AssistantOperation;
  language: AssistantLanguage;
  businessDate: string;
  headline: string;
  explanation: string;
  emptyResult: boolean;
  todaySales: TodaySalesData | null;
  reorderReview: ReorderReviewData | null;
  overdueCustomers: OverdueCustomersData | null;
  outstandingCustomers: OutstandingCustomersData | null;
  topSellingProducts: TopSellingProductsData | null;
  examples: SupportedQuestionExample[];
}

export type ActivityEventType = 'SALE_RECORDED' | 'LATER_PAYMENT' | 'STOCK_ADJUSTMENT';

export interface RecentActivityItem {
  eventType: ActivityEventType;
  eventId: string;
  occurredAt: string;
  saleId: string | null;
  saleReference: string | null;
  saleTotal: number | null;
  amountReceivedAtCheckout: number | null;
  paymentId: string | null;
  paymentAmount: number | null;
  customerId: string | null;
  customerName: string | null;
  productId: string | null;
  productName: string | null;
  productSku: string | null;
  quantityDelta: number | null;
  balanceBefore: number | null;
  balanceAfter: number | null;
  adjustmentReason: string | null;
}

export interface WorkspaceOverviewResponse {
  businessDate: string;
  salesTodayAmount: number;
  salesTodayCount: number;
  paymentsReceivedToday: number;
  outstandingNow: number;
  overdueNow: number;
  totalProducts: number;
  totalNeedsAttentionProducts: number;
  needsAttentionProducts: LowStockProductItem[];
  totalOverdueReceipts: number;
  overdueReceipts: OverdueReceiptItem[];
  recentActivity: RecentActivityItem[];
}

export interface RevisedLineInfo {
  productId: string;
  productName: string;
  sku: string;
  currentUnitPrice: number;
  quantity: number;
  lineTotal: number;
}

export interface PriceChangedDetails {
  revisedItems: RevisedLineInfo[];
  revisedTotal: number;
}

export interface InsufficientStockItem {
  productId: string;
  productName: string;
  sku: string;
  requestedQuantity: number;
  availableStock: number;
}

export interface InsufficientStockDetails {
  insufficientItems: InsufficientStockItem[];
}

export interface AuthSessionResponse {
  user: UserSummary;
  workspace: WorkspaceSummary | null;
}

export interface ApiErrorPayload {
  code?: string;
  message?: string;
  fieldErrors?: Record<string, string>;
  details?: unknown;
}

export class ApiClientError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: Record<string, string>;
  readonly details: unknown;
  readonly retryAfterSeconds: number | null;

  constructor(
    status: number,
    code: string,
    message: string,
    fieldErrors: Record<string, string> = {},
    details: unknown = null,
    retryAfterSeconds: number | null = null,
  ) {
    super(message);
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
    this.details = details;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

function parseRetryAfterHeader(
  rawHeader: string | null,
  details: unknown,
): number | null {
  if (rawHeader) {
    const trimmed = rawHeader.trim();
    if (/^\d+$/.test(trimmed)) {
      const secs = Number(trimmed);
      if (Number.isFinite(secs) && secs > 0) {
        return secs;
      }
    } else {
      const parsedDate = Date.parse(trimmed);
      if (!Number.isNaN(parsedDate)) {
        const deltaSecs = Math.ceil((parsedDate - Date.now()) / 1000);
        if (deltaSecs > 0) {
          return deltaSecs;
        }
      }
    }
  }
  if (details && typeof details === 'object' && 'retryAfterSeconds' in details) {
    const rawDetail = (details as { retryAfterSeconds?: unknown }).retryAfterSeconds;
    if (typeof rawDetail === 'number' && Number.isFinite(rawDetail) && rawDetail > 0) {
      return Math.ceil(rawDetail);
    }
  }
  return null;
}

function readCookie(name: string): string | null {
  const prefix = `${name}=`;
  const parts = document.cookie.split(';');
  for (const raw of parts) {
    const trimmed = raw.trim();
    if (trimmed.startsWith(prefix)) {
      return decodeURIComponent(trimmed.slice(prefix.length));
    }
  }
  return null;
}

async function ensureCsrfToken(): Promise<string | null> {
  const existing = readCookie('XSRF-TOKEN');
  if (existing) return existing;

  const res = await fetch('/api/auth/csrf', {
    method: 'GET',
    credentials: 'include',
  });
  if (res.ok) {
    const data = (await res.json().catch(() => null)) as { token?: string } | null;
    return readCookie('XSRF-TOKEN') ?? data?.token ?? null;
  }
  return null;
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers);

  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  if (method !== 'GET' && method !== 'HEAD' && method !== 'OPTIONS') {
    const csrfToken = await ensureCsrfToken();
    if (csrfToken) {
      headers.set('X-XSRF-TOKEN', csrfToken);
    }
  }

  const response = await fetch(path, {
    ...init,
    method,
    headers,
    credentials: 'include',
  });

  if (!response.ok) {
    const payload = (await response.json().catch(() => null)) as ApiErrorPayload | null;
    const retryAfterSeconds = parseRetryAfterHeader(
      response.headers.get('Retry-After'),
      payload?.details ?? null,
    );
    const fallback429 = retryAfterSeconds
      ? `Too many requests. Please wait ${retryAfterSeconds} ${retryAfterSeconds === 1 ? 'second' : 'seconds'} before trying again.`
      : 'Too many requests. Please wait a moment before trying again.';
    const message =
      payload?.message ||
      (response.status === 429
        ? fallback429
        : response.status === 401
          ? 'Your session has expired. Please sign in again.'
          : 'Something went wrong. Please try again.');
    throw new ApiClientError(
      response.status,
      payload?.code || (response.status === 429 ? 'RATE_LIMITED' : 'REQUEST_FAILED'),
      message,
      payload?.fieldErrors ?? {},
      payload?.details ?? null,
      retryAfterSeconds,
    );
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return (await response.json()) as T;
}

export const api = {
  getSession(): Promise<AuthSessionResponse> {
    return request<AuthSessionResponse>('/api/auth/me');
  },

  register(payload: {
    fullName: string;
    email: string;
    password: string;
  }): Promise<AuthSessionResponse> {
    return request<AuthSessionResponse>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  login(payload: { email: string; password: string }): Promise<AuthSessionResponse> {
    return request<AuthSessionResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  logout(): Promise<{ message: string }> {
    return request<{ message: string }>('/api/auth/logout', {
      method: 'POST',
    });
  },

  createWorkspace(businessName: string): Promise<WorkspaceDetail> {
    return request<WorkspaceDetail>('/api/workspaces', {
      method: 'POST',
      body: JSON.stringify({ businessName }),
    });
  },

  getCurrentWorkspace(): Promise<WorkspaceDetail> {
    return request<WorkspaceDetail>('/api/workspaces/current');
  },

  getWorkspaceById(workspaceId: string): Promise<WorkspaceDetail> {
    if (isDemoWorkspace(workspaceId)) {
      return request<WorkspaceDetail>('/api/demo/workspace');
    }
    return request<WorkspaceDetail>(`/api/workspaces/${encodeURIComponent(workspaceId)}`);
  },

  listProducts(
    workspaceId: string,
    params: { q?: string; attentionOnly?: boolean; supplierId?: string } = {},
  ): Promise<InventoryListResponse> {
    const search = new URLSearchParams();
    if (params.q?.trim()) {
      search.set('q', params.q.trim());
    }
    if (params.attentionOnly) {
      if (isDemoWorkspace(workspaceId)) {
        search.set('needsAttention', 'true');
      } else {
        search.set('attentionOnly', 'true');
      }
    }
    if (params.supplierId?.trim()) {
      if (isDemoWorkspace(workspaceId)) {
        search.set('supplierFilter', params.supplierId.trim());
      } else {
        search.set('supplierId', params.supplierId.trim());
      }
    }
    const qs = search.toString();
    if (isDemoWorkspace(workspaceId)) {
      return request<InventoryListResponse>(`/api/demo/products${qs ? `?${qs}` : ''}`);
    }
    return request<InventoryListResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/products${qs ? `?${qs}` : ''}`,
    );
  },

  createProduct(
    workspaceId: string,
    payload: {
      name: string;
      sku: string;
      sellingPrice: number;
      openingStock: number;
      lowStockThreshold: number;
      preferredSupplierId?: string | null;
    },
  ): Promise<ProductItem> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<ProductItem>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/products`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },

  updateProduct(
    workspaceId: string,
    productId: string,
    payload: {
      name: string;
      sku: string;
      sellingPrice: number;
      lowStockThreshold: number;
      preferredSupplierId?: string | null;
    },
  ): Promise<ProductItem> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<ProductItem>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/products/${encodeURIComponent(productId)}`,
      {
        method: 'PATCH',
        body: JSON.stringify(payload),
      },
    );
  },

  adjustStock(
    workspaceId: string,
    productId: string,
    payload: { delta: number; reason: string },
  ): Promise<AdjustStockResponse> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<AdjustStockResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/products/${encodeURIComponent(productId)}/adjustments`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },

  listMovements(workspaceId: string, productId: string): Promise<StockMovementItem[]> {
    if (isDemoWorkspace(workspaceId)) {
      return request<StockMovementItem[]>(
        `/api/demo/products/${encodeURIComponent(productId)}/movements`,
      );
    }
    return request<StockMovementItem[]>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/products/${encodeURIComponent(productId)}/movements`,
    );
  },

  confirmPaidSale(
    workspaceId: string,
    payload: ConfirmSaleRequest,
  ): Promise<SaleReceiptResponse> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<SaleReceiptResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/sales`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },

  listRecentSales(workspaceId: string): Promise<SaleSummaryResponse[]> {
    if (isDemoWorkspace(workspaceId)) {
      return request<SaleSummaryResponse[]>('/api/demo/sales');
    }
    return request<SaleSummaryResponse[]>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/sales`,
    );
  },

  getSaleReceipt(workspaceId: string, saleId: string): Promise<SaleReceiptResponse> {
    if (isDemoWorkspace(workspaceId)) {
      return request<SaleReceiptResponse>(`/api/demo/sales/${encodeURIComponent(saleId)}`);
    }
    return request<SaleReceiptResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/sales/${encodeURIComponent(saleId)}`,
    );
  },

  recordReceiptPayment(
    workspaceId: string,
    saleId: string,
    payload: { requestId: string; amount: number },
  ): Promise<SaleReceiptResponse> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<SaleReceiptResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/sales/${encodeURIComponent(saleId)}/payments`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },

  listCustomers(workspaceId: string, q?: string): Promise<CustomerSummaryItem[]> {
    const search = new URLSearchParams();
    if (q?.trim()) {
      search.set('q', q.trim());
    }
    const qs = search.toString();
    if (isDemoWorkspace(workspaceId)) {
      return request<CustomerSummaryItem[]>(`/api/demo/customers${qs ? `?${qs}` : ''}`);
    }
    return request<CustomerSummaryItem[]>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/customers${qs ? `?${qs}` : ''}`,
    );
  },

  createCustomer(
    workspaceId: string,
    payload: { name: string; phone?: string | null },
  ): Promise<CustomerSummaryItem> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<CustomerSummaryItem>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/customers`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },

  updateCustomer(
    workspaceId: string,
    customerId: string,
    payload: { name: string; phone?: string | null },
  ): Promise<CustomerSummaryItem> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<CustomerSummaryItem>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/customers/${encodeURIComponent(customerId)}`,
      {
        method: 'PATCH',
        body: JSON.stringify(payload),
      },
    );
  },

  getCustomerDetail(workspaceId: string, customerId: string): Promise<CustomerDetailResponse> {
    if (isDemoWorkspace(workspaceId)) {
      return request<CustomerDetailResponse>(
        `/api/demo/customers/${encodeURIComponent(customerId)}`,
      );
    }
    return request<CustomerDetailResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/customers/${encodeURIComponent(customerId)}`,
    );
  },

  listSuppliers(workspaceId: string, q?: string): Promise<SupplierSummaryItem[]> {
    const search = new URLSearchParams();
    if (q?.trim()) {
      search.set('q', q.trim());
    }
    const qs = search.toString();
    if (isDemoWorkspace(workspaceId)) {
      return request<SupplierSummaryItem[]>(`/api/demo/suppliers${qs ? `?${qs}` : ''}`);
    }
    return request<SupplierSummaryItem[]>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/suppliers${qs ? `?${qs}` : ''}`,
    );
  },

  createSupplier(
    workspaceId: string,
    payload: {
      name: string;
      contactPerson?: string | null;
      phone?: string | null;
      notes?: string | null;
    },
  ): Promise<SupplierSummaryItem> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<SupplierSummaryItem>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/suppliers`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },

  updateSupplier(
    workspaceId: string,
    supplierId: string,
    payload: {
      name: string;
      contactPerson?: string | null;
      phone?: string | null;
      notes?: string | null;
    },
  ): Promise<SupplierSummaryItem> {
    if (isDemoWorkspace(workspaceId)) return demoReadOnlyRejection();
    return request<SupplierSummaryItem>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/suppliers/${encodeURIComponent(supplierId)}`,
      {
        method: 'PATCH',
        body: JSON.stringify(payload),
      },
    );
  },

  getSupplierDetail(workspaceId: string, supplierId: string): Promise<SupplierDetailResponse> {
    if (isDemoWorkspace(workspaceId)) {
      return request<SupplierDetailResponse>(
        `/api/demo/suppliers/${encodeURIComponent(supplierId)}`,
      );
    }
    return request<SupplierDetailResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/suppliers/${encodeURIComponent(supplierId)}`,
    );
  },

  getWorkspaceOverview(workspaceId: string): Promise<WorkspaceOverviewResponse> {
    if (isDemoWorkspace(workspaceId)) {
      return request<WorkspaceOverviewResponse>('/api/demo/overview');
    }
    return request<WorkspaceOverviewResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/overview`,
    );
  },

  askAssistant(
    workspaceId: string,
    payload: AskAssistantRequest,
  ): Promise<AskAssistantResponse> {
    if (isDemoWorkspace(workspaceId)) {
      const search = new URLSearchParams();
      if (payload.operation) {
        search.set('operation', payload.operation);
      }
      if (payload.language) {
        search.set('language', payload.language);
      }
      const qs = search.toString();
      return request<AskAssistantResponse>(`/api/demo/assistant${qs ? `?${qs}` : ''}`);
    }
    return request<AskAssistantResponse>(
      `/api/workspaces/${encodeURIComponent(workspaceId)}/assistant/ask`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    );
  },
};
