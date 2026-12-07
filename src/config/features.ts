export const FEATURE_KEYS = [
  'routingFree',
  'routingPremium',
  'routingOffline',
  'maps2d',
  'maps3d',
  'loungeQuests',
  'loungeWheel',
  'loungeVouchers',
  'elevation',
  'batteryEstimate',
] as const;

export type FeatureKey = (typeof FEATURE_KEYS)[number];

export type FeatureStatus =
  | 'disabled'
  | 'demo'
  | 'beta'
  | 'production';

export interface FeatureCapability {
  status: FeatureStatus;
  label: string;
  reason?: string;
  requiresAuth?: boolean;
  requiresPremium?: boolean;
  requiresNetwork?: boolean;
}

/**
 * Fail-closed defaults:
 * - Premium bleibt disabled, solange Wallet/Jobs nicht abgenommen sind.
 * - Offline bleibt disabled, solange kein sauberer Offline-Fallback existiert.
 * - Akku-/Elevationswerte dürfen ohne echte Quelle nicht erfunden werden.
 */
export const FEATURES: Record<FeatureKey, FeatureCapability> = {
  routingFree: {
    status: 'demo',
    label: 'Routing (frei)',
    reason: 'Pilotbetrieb/Betreiberabnahme und Fehlerpfade offen',
    requiresNetwork: true,
  },
  routingPremium: {
    status: 'disabled',
    label: 'Routing (Premium/KI)',
    reason: 'Wallet-Gates, Job-State, Refund und Timeout nicht abgenommen',
    requiresAuth: true,
    requiresPremium: true,
    requiresNetwork: true,
  },
  routingOffline: {
    status: 'disabled',
    label: 'Routing (offline)',
    reason: 'Kein verlässlicher Offline-Korridor; keine Exceptions im Flugmodus',
  },
  maps2d: {
    status: 'beta',
    label: '2D-Karte',
    reason: 'Geräteabnahme und Offline-Verhalten offen',
    requiresNetwork: true,
  },
  maps3d: {
    status: 'disabled',
    label: '3D-Karte (Premium)',
    reason: 'Token-/Entitlement-Gate und Fail-closed nicht abgenommen',
    requiresAuth: true,
    requiresPremium: true,
    requiresNetwork: true,
  },
  loungeQuests: {
    status: 'demo',
    label: 'Lounge: Quests',
    reason: 'Demo/lokal, keine sichere serverseitige Tokenquelle',
  },
  loungeWheel: {
    status: 'beta',
    label: 'Lounge: Glücksrad',
    reason: 'Serverseitig vorhanden, Idempotenz/Rate-Limits noch zu testen',
    requiresAuth: true,
  },
  loungeVouchers: {
    status: 'demo',
    label: 'Lounge: Gutscheine',
    reason: 'Partnerbestätigung extern ausstehend',
    requiresAuth: true,
  },
  elevation: {
    status: 'demo',
    label: 'Höhenprofil',
    reason: 'Nur echte Route-/GPS-/API-Daten anzeigen, sonst keine Daten',
  },
  batteryEstimate: {
    status: 'disabled',
    label: 'Akku-Schätzung',
    reason: 'Keine echte Quelle; keine Fallback-Werte wie 80 Wh',
  },
};

export function getFeature(key: FeatureKey): FeatureCapability {
  return FEATURES[key];
}

export function isFeatureVisible(key: FeatureKey): boolean {
  return FEATURES[key].status !== 'disabled';
}

export function isFeatureProduction(key: FeatureKey): boolean {
  return FEATURES[key].status === 'production';
}

export function featureUiLabel(key: FeatureKey): string {
  const feature = FEATURES[key];

  if (feature.status === 'production') {
    return feature.label;
  }

  const statusLabel =
    feature.status === 'demo'
      ? 'Demo'
      : feature.status === 'beta'
        ? 'Beta'
        : 'Deaktiviert';

  return `${feature.label} (${statusLabel})`;
}
