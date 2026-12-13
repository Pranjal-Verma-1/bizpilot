export interface DemoInventoryConfig {
  shopName: string;
  productName: string;
  initialStock: number;
  unitPrice: number;
  lowStockThreshold: number;
  saleQuantity: number;
  amountReceived: number;
}

export const DEMO_CONFIG: DemoInventoryConfig = {
  shopName: 'Patel Stores',
  productName: 'A5 notebooks',
  initialStock: 12,
  unitPrice: 200,
  lowStockThreshold: 10,
  saleQuantity: 3,
  amountReceived: 400,
};

export interface DerivedSaleMetrics {
  saleTotal: number;
  outstandingAmount: number;
  remainingStock: number;
  belowThresholdBy: number;
  isRemainingLowStock: boolean;
}

export function deriveSaleMetrics(config: DemoInventoryConfig = DEMO_CONFIG): DerivedSaleMetrics {
  const saleTotal = config.saleQuantity * config.unitPrice;
  const outstandingAmount = saleTotal - config.amountReceived;
  const remainingStock = config.initialStock - config.saleQuantity;
  const belowThresholdBy = Math.max(0, config.lowStockThreshold - remainingStock);

  return {
    saleTotal,
    outstandingAmount,
    remainingStock,
    belowThresholdBy,
    isRemainingLowStock: remainingStock < config.lowStockThreshold,
  };
}

export function formatRupees(amount: number): string {
  return `₹${amount.toLocaleString('en-IN')}`;
}
