import { useCallback, useEffect, useState } from 'react';

export function useRetryCooldown(scopeKey = 'default') {
  const [expiries, setExpiries] = useState<Record<string, number>>({});
  const [nowMs, setNowMs] = useState(() => Date.now());

  const activeExpiry = expiries[scopeKey] ?? 0;
  const cooldownSeconds =
    activeExpiry > nowMs ? Math.max(1, Math.ceil((activeExpiry - nowMs) / 1000)) : 0;

  const hasAnyActive = Object.values(expiries).some((exp) => exp > nowMs);

  useEffect(() => {
    if (!hasAnyActive) return;
    const timer = window.setInterval(() => {
      const current = Date.now();
      setNowMs(current);
      setExpiries((prev) => {
        let changed = false;
        const next: Record<string, number> = {};
        for (const [k, exp] of Object.entries(prev)) {
          if (exp > current) {
            next[k] = exp;
          } else {
            changed = true;
          }
        }
        return changed ? next : prev;
      });
    }, 1000);
    return () => window.clearInterval(timer);
  }, [hasAnyActive]);

  const startCooldown = useCallback(
    (seconds: number | null | undefined, targetKey?: string) => {
      if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds <= 0) {
        return;
      }
      const bounded = Math.max(1, Math.min(3600, Math.ceil(seconds)));
      const now = Date.now();
      const key = targetKey ?? scopeKey;
      setNowMs(now);
      setExpiries((prev) => ({
        ...prev,
        [key]: now + bounded * 1000,
      }));
    },
    [scopeKey],
  );

  const clearCooldown = useCallback(
    (targetKey?: string) => {
      const key = targetKey ?? scopeKey;
      setExpiries((prev) => {
        if (!(key in prev)) return prev;
        const next = { ...prev };
        delete next[key];
        return next;
      });
    },
    [scopeKey],
  );

  return { cooldownSeconds, startCooldown, clearCooldown };
}
