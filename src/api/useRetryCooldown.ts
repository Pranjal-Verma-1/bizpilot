import { useCallback, useEffect, useState } from 'react';

export function useRetryCooldown() {
  const [cooldownSeconds, setCooldownSeconds] = useState(0);

  useEffect(() => {
    if (cooldownSeconds <= 0) return;
    const timer = window.setInterval(() => {
      setCooldownSeconds((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [cooldownSeconds > 0]);

  const startCooldown = useCallback((seconds: number | null | undefined) => {
    if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds <= 0) {
      return;
    }
    const bounded = Math.max(1, Math.min(3600, Math.ceil(seconds)));
    setCooldownSeconds(bounded);
  }, []);

  const clearCooldown = useCallback(() => {
    setCooldownSeconds(0);
  }, []);

  return { cooldownSeconds, startCooldown, clearCooldown };
}
