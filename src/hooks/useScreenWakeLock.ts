import { useState, useEffect, useCallback, useRef } from 'react';

export function useScreenWakeLock(enabled: boolean = false) {
  const [isSupported] = useState<boolean>(
    typeof window !== 'undefined' && 'wakeLock' in navigator
  );
  const [isLocked, setIsLocked] = useState<boolean>(false);
  const wakeLockSentinelRef = useRef<any>(null);

  const requestWakeLock = useCallback(async () => {
    if (!isSupported) return false;
    try {
      if (wakeLockSentinelRef.current) return true;
      const sentinel = await (navigator as any).wakeLock.request('screen');
      wakeLockSentinelRef.current = sentinel;
      setIsLocked(true);

      sentinel.addEventListener('release', () => {
        if (wakeLockSentinelRef.current === sentinel) {
          wakeLockSentinelRef.current = null;
          setIsLocked(false);
        }
      });
      return true;
    } catch (err) {
      console.warn('[WakeLock] Request failed:', err);
      setIsLocked(false);
      return false;
    }
  }, [isSupported]);

  const releaseWakeLock = useCallback(async () => {
    const sentinel = wakeLockSentinelRef.current;
    if (!sentinel) return;
    wakeLockSentinelRef.current = null;
    try {
      await sentinel.release();
    } catch (e) {
      console.warn('[WakeLock] Release error:', e);
    }
    setIsLocked(false);
  }, []);

  // Automatically acquire or release based on enabled state
  useEffect(() => {
    if (enabled) {
      void requestWakeLock();
    } else {
      void releaseWakeLock();
    }
    return () => {
      void releaseWakeLock();
    };
  }, [enabled, requestWakeLock, releaseWakeLock]);

  // Re-acquire lock if tab regains visibility
  useEffect(() => {
    const handleVisibilityChange = async () => {
      if (document.visibilityState === 'visible' && enabled && !wakeLockSentinelRef.current) {
        await requestWakeLock();
      }
    };
    document.addEventListener('visibilitychange', handleVisibilityChange);
    return () => {
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [enabled, requestWakeLock]);

  return {
    isSupported,
    isLocked,
    requestWakeLock,
    releaseWakeLock,
  };
}
