import { afterEach, describe, expect, it, jest } from '@jest/globals';

const mockDelete: any = jest.fn();
const mockGetFiles: any = jest.fn();
const mockWhere: any = jest.fn();
const mockLimit: any = jest.fn();
const mockGetExpired: any = jest.fn();
const mockOutboxDelete: any = jest.fn();
const mockOrderBy: any = jest.fn();
const mockStartAfter: any = jest.fn();
const mockWarn: any = jest.fn();
const mockCollection: any = jest.fn();
const originalWarn = console.warn;

jest.mock('firebase-admin/firestore', () => ({
  FieldPath: { documentId: jest.fn() },
  FieldValue: { increment: jest.fn(), serverTimestamp: jest.fn() },
  Timestamp: { fromMillis: (millis: number) => ({ millis }) },
  getFirestore: () => ({ collection: mockCollection }),
}));
jest.mock('firebase-admin/storage', () => ({
  getStorage: () => ({ bucket: () => ({ getFiles: mockGetFiles }) }),
}));
jest.mock('firebase-admin/functions', () => ({
  getFunctions: () => ({ taskQueue: jest.fn(() => ({ enqueue: jest.fn() })) }),
}));
jest.mock('firebase-functions/v2/https', () => ({
  HttpsError: class HttpsError extends Error {},
  onCall: (options: unknown, handler: unknown) => handler,
}));
jest.mock('firebase-functions/v2/scheduler', () => ({
  onSchedule: (options: unknown, handler: (event?: unknown) => Promise<void>) => ({ run: handler }),
}));
jest.mock('firebase-functions/tasks', () => ({ onTaskDispatched: (options: unknown, handler: unknown) => handler }));
jest.mock('firebase-functions/params', () => ({ defineString: () => ({ value: () => '' }) }));
jest.mock('../src/routing/contracts', () => ({
  RoutingError: class RoutingError extends Error {},
  ROUTING_CONSENT_VERSION: '1',
  ROUTING_LIMITS: { defaultTokenPrice: 1 },
}));
jest.mock('../src/routing/validation', () => ({ parseRouteRequest: jest.fn(), validateRoute: jest.fn() }));
jest.mock('../src/routing/freeRoute', () => ({
  isOperatorConfig: jest.fn(), operatorRoutingBase: jest.fn(), operatorRoutingUrl: jest.fn(), parseBRouterTrack: jest.fn(),
}));
jest.mock('../src/routing/placeSearch', () => ({ consumeRoutingLimit: jest.fn() }));
jest.mock('../src/wallet/firestoreLedger', () => ({ prepareWalletMutation: jest.fn() }));
jest.mock('../src/routing/aiProvider', () => ({
  chooseRouteCandidate: jest.fn(), RouteAiProviderError: class RouteAiProviderError extends Error {},
  scoreRouteCandidates: jest.fn(), routeAiApiKey: { value: jest.fn() }, routeAiModel: { value: jest.fn() },
  routeAiProvider: { value: jest.fn() }, routeAiSecrets: [], routePremiumRelease: { value: jest.fn() },
}));
jest.mock('../src/routing/openRouteService', () => ({
  fetchOpenRouteServiceCandidates: jest.fn(), OpenRouteServiceError: class OpenRouteServiceError extends Error {},
  routeEngine: { value: jest.fn() }, routeProviderApiKey: { value: jest.fn() }, routeProviderSecrets: [],
}));

import { cleanupExpiredRouteArtifacts } from '../src/routing/premiumRoute';

afterEach(() => {
  console.warn = originalWarn;
  jest.resetAllMocks();
});

describe('cleanupExpiredRouteArtifacts', () => {
  const runCleanup = () => (cleanupExpiredRouteArtifacts as unknown as { run: () => Promise<void> }).run();

  const setupMockQuery = () => {
    const query: any = {
      orderBy: mockOrderBy,
      limit: mockLimit,
      startAfter: mockStartAfter,
      get: mockGetExpired,
    };
    mockWhere.mockReturnValue(query);
    mockOrderBy.mockReturnValue(query);
    mockLimit.mockReturnValue(query);
    mockStartAfter.mockReturnValue(query);
    return query;
  };

  it('deletes an expired job, its archived files, and its outbox entry', async () => {
    const expiredDoc = { id: 'expired-job', data: () => ({ userId: 'user-1' }), ref: { delete: mockDelete } };
    setupMockQuery();
    mockGetExpired.mockResolvedValueOnce({ docs: [expiredDoc] }).mockResolvedValueOnce({ docs: [] });
    mockGetFiles.mockResolvedValue([[{ delete: (jest.fn() as any).mockResolvedValue(undefined) }]]);
    mockCollection.mockImplementation((name: string) => {
      if (name === 'premium_route_jobs') return { where: mockWhere };
      return { doc: jest.fn(() => ({ delete: mockOutboxDelete })) };
    });

    await runCleanup();

    expect(mockGetFiles).toHaveBeenCalledWith({ prefix: 'users/user-1/route-archive/expired-job/' });
    expect(mockOutboxDelete).toHaveBeenCalledTimes(1);
    expect(mockDelete).toHaveBeenCalledTimes(1);
    expect(mockOutboxDelete.mock.invocationCallOrder[0]).toBeLessThan(mockDelete.mock.invocationCallOrder[0]);
  });

  it('retains the job and outbox entry when storage deletion fails', async () => {
    const expiredDoc = { id: 'expired-job', data: () => ({ userId: 'user-1' }), ref: { delete: mockDelete } };
    setupMockQuery();
    mockGetExpired.mockResolvedValueOnce({ docs: [expiredDoc] }).mockResolvedValueOnce({ docs: [] });
    mockGetFiles.mockRejectedValue(new Error('storage unavailable'));
    console.warn = mockWarn;
    mockCollection.mockImplementation((name: string) => {
      if (name === 'premium_route_jobs') return { where: mockWhere };
      return { doc: jest.fn(() => ({ delete: mockOutboxDelete })) };
    });

    await runCleanup();

    expect(mockDelete).not.toHaveBeenCalled();
    expect(mockOutboxDelete).not.toHaveBeenCalled();
    expect(mockWarn).toHaveBeenCalled();
  });

  it('retains the job when deleting an archived file fails', async () => {
    const expiredDoc = { id: 'expired-job', data: () => ({ userId: 'user-1' }), ref: { delete: mockDelete } };
    setupMockQuery();
    mockGetExpired.mockResolvedValueOnce({ docs: [expiredDoc] }).mockResolvedValueOnce({ docs: [] });
    mockGetFiles.mockResolvedValue([[{ delete: (jest.fn() as any).mockRejectedValue(new Error('storage unavailable')) }]]);
    console.warn = mockWarn;
    mockCollection.mockImplementation((name: string) => {
      if (name === 'premium_route_jobs') return { where: mockWhere };
      return { doc: jest.fn(() => ({ delete: mockOutboxDelete })) };
    });

    await runCleanup();

    expect(mockDelete).not.toHaveBeenCalled();
    expect(mockOutboxDelete).not.toHaveBeenCalled();
    expect(mockWarn).toHaveBeenCalled();
  });

  it('retains the job when deleting its outbox entry fails', async () => {
    const expiredDoc = { id: 'expired-job', data: () => ({ userId: 'user-1' }), ref: { delete: mockDelete } };
    setupMockQuery();
    mockGetExpired.mockResolvedValueOnce({ docs: [expiredDoc] }).mockResolvedValueOnce({ docs: [] });
    mockGetFiles.mockResolvedValue([[]]);
    mockOutboxDelete.mockRejectedValue(new Error('outbox unavailable'));
    console.warn = mockWarn;
    mockCollection.mockImplementation((name: string) => {
      if (name === 'premium_route_jobs') return { where: mockWhere };
      return { doc: jest.fn(() => ({ delete: mockOutboxDelete })) };
    });

    await runCleanup();

    expect(mockOutboxDelete).toHaveBeenCalledTimes(1);
    expect(mockDelete).not.toHaveBeenCalled();
    expect(mockWarn).toHaveBeenCalled();
  });

  it('continues through later batches after a storage failure', async () => {
    const first = { id: 'failed-job', data: () => ({ userId: 'user-1' }), ref: { delete: mockDelete } };
    const second = { id: 'later-job', data: () => ({ userId: 'user-1' }), ref: { delete: mockDelete } };
    setupMockQuery();
    mockGetExpired
      .mockResolvedValueOnce({ docs: [first] })
      .mockResolvedValueOnce({ docs: [second] })
      .mockResolvedValueOnce({ docs: [] });
    console.warn = mockWarn;
    mockGetFiles
      .mockRejectedValueOnce(new Error('storage unavailable'))
      .mockResolvedValueOnce([[{ delete: (jest.fn() as any).mockResolvedValue(undefined) }]]);
    mockCollection.mockImplementation((name: string) => {
      if (name === 'premium_route_jobs') return { where: mockWhere };
      return { doc: jest.fn(() => ({ delete: mockOutboxDelete })) };
    });

    await runCleanup();

    expect(mockStartAfter).toHaveBeenCalledWith(first);
    expect(mockDelete).toHaveBeenCalledTimes(1);
    expect(mockOutboxDelete).toHaveBeenCalledTimes(1);
  });

  it('does not delete anything when no jobs have reached the retention cutoff', async () => {
    setupMockQuery();
    mockGetExpired.mockResolvedValue({ docs: [] });
    mockCollection.mockReturnValue({ where: mockWhere });

    await runCleanup();

    expect(mockGetFiles).not.toHaveBeenCalled();
    expect(mockDelete).not.toHaveBeenCalled();
  });
});
