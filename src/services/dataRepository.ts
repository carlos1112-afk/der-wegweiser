import { collection, doc, getDoc, getDocs, setDoc, query, where } from 'firebase/firestore';
import { db } from '../firebase';
import type { ChargingStation, UserPreferences, UserMemoryPattern, TokenAccount, Route } from '../types/navigation';
import { ChargingStationImportService } from './chargingStationImportService';
import { ConsentService } from './consentService';

// Haversine distance utility
function getDistanceFromLatLonInM(lat1: number, lon1: number, lat2: number, lon2: number) {
  const R = 6371e3; // Radius of the earth in m
  const dLat = (lat2 - lat1) * Math.PI / 180;
  const dLon = (lon2 - lon1) * Math.PI / 180;
  const a =
    Math.sin(dLat/2) * Math.sin(dLat/2) +
    Math.cos(lat1 * Math.PI / 180) * Math.cos(lat2 * Math.PI / 180) *
    Math.sin(dLon/2) * Math.sin(dLon/2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1-a));
  return R * c; // Distance in m
}

// UGC Profanity & Spam Filter (Apple Guideline 1.2 Compliance)
const PROFANITY_PATTERN = /\b(hure|nazi|hitler|arsch|fick|schei[sß]|idiot|bastard|fotze|wichser|spast|penis|porn|viagra|casino)\b/i;

export function filterUgcText(text: string): { isClean: boolean; reason?: string } {
  if (!text || !text.trim()) return { isClean: true };
  if (PROFANITY_PATTERN.test(text)) {
    return { isClean: false, reason: 'Beitrag enthält unzulässige oder beleidigende Ausdrücke.' };
  }
  if (text.length > 500) {
    return { isClean: false, reason: 'Text überschreitet die Maximallänge von 500 Zeichen.' };
  }
  return { isClean: true };
}

export interface IDataRepository {
  // Charging Stations
  getChargingStations(bounds?: { minLat: number; maxLat: number; minLng: number; maxLng: number }): Promise<ChargingStation[]>;
  addChargingStation(station: Omit<ChargingStation, 'id' | 'createdAt'>): Promise<ChargingStation>;

  // User Preferences & Memory Graph
  getUserPreferences(userId: string): Promise<UserPreferences>;
  saveUserPreferences(preferences: UserPreferences): Promise<void>;
  getUserMemoryPattern(userId: string): Promise<UserMemoryPattern>;
  updateUserMemoryPattern(userId: string, memory: Partial<UserMemoryPattern>): Promise<void>;

  // Token Account
  getTokenAccount(userId: string): Promise<TokenAccount>;
  addTokens(userId: string, amount: number, reason: string): Promise<number>;
  deductToken(userId: string, amount: number): Promise<boolean>;

  // Routes
  saveRoute(userId: string, route: Route): Promise<string>;
  getSavedRoutes(userId: string): Promise<Route[]>;

  // UGC Content Reporting (Apple Guideline 1.2)
  reportContent(report: { contentType: 'station' | 'review' | 'route'; contentId: string; reason: string; reportedByUserId?: string }): Promise<void>;
}

// In-Memory & LocalStorage Fallback Cache with Live Firebase Firestore integration
class LocalAndFirestoreRepository implements IDataRepository {
  private memoryStations: ChargingStation[] = [];
  private tokenAccountsCache: Map<string, TokenAccount> = new Map();

  async getChargingStations(bounds?: { minLat: number; maxLat: number; minLng: number; maxLng: number }): Promise<ChargingStation[]> {
    let firestoreStations: ChargingStation[] = [];
    try {
      const querySnapshot = await getDocs(collection(db, 'charging_stations'));
      firestoreStations = querySnapshot.docs.map(doc => {
        const data = doc.data();
        return {
          ...data,
          id: doc.id,
        } as ChargingStation;
      });

      // Cache the retrieved stations in LocalStorage for robust offline capabilities
      localStorage.setItem('der_wegweiser_stations', JSON.stringify(firestoreStations));
    } catch (error) {
      console.warn('Firestore getChargingStations failed, falling back to LocalStorage cache:', error);
      // Retrieve from LocalStorage cache
      const saved = localStorage.getItem('der_wegweiser_stations');
      if (saved) {
        try {
          firestoreStations = JSON.parse(saved);
        } catch (e) {
          console.warn('Could not parse local stations cache', e);
        }
      }
    }

    // Merge in-memory default stations and firestore/cached stations, ensuring uniqueness by ID
    const allStations = [...this.memoryStations];
    const stationIds = new Set(allStations.map((station) => station.id));
    for (const fs of firestoreStations) {
      if (!stationIds.has(fs.id)) {
        allStations.push(fs);
        stationIds.add(fs.id);
      }
    }

    // Filter by bounds if specified
    if (bounds) {
      const filtered = allStations.filter(s =>
        s.lat >= bounds.minLat &&
        s.lat <= bounds.maxLat &&
        s.lng >= bounds.minLng &&
        s.lng <= bounds.maxLng
      );

      try {
        const osmStations = await ChargingStationImportService.fetchFromOSM({
          south: bounds.minLat,
          west: bounds.minLng,
          north: bounds.maxLat,
          east: bounds.maxLng
        });

        for (const osm of osmStations) {
          const isDuplicate = filtered.some(existing =>
            getDistanceFromLatLonInM(existing.lat, existing.lng, osm.lat, osm.lng) < 50
          );
          if (!isDuplicate) {
            filtered.push(osm);
          }
        }
      } catch (err) {
        console.error('Error merging OSM stations:', err);
      }

      return filtered;
    }
    return allStations;
  }

  async addChargingStation(station: Omit<ChargingStation, 'id' | 'createdAt'> & { id?: string }): Promise<ChargingStation> {
    if (!station.name || !station.name.trim()) {
      throw new Error('Name der Ladesäule ist erforderlich.');
    }
    if (typeof station.lat !== 'number' || typeof station.lng !== 'number' || isNaN(station.lat) || isNaN(station.lng)) {
      throw new Error('Ungültiger Standort der Ladesäule.');
    }
    const ugcCheck = filterUgcText(station.name);
    if (!ugcCheck.isClean) {
      const rejectedStation: ChargingStation = {
        ...station,
        id: station.id ?? `cs-rejected-${Date.now()}`,
        createdAt: new Date().toISOString(),
        syncStatus: 'rejected',
      };
      throw new Error(ugcCheck.reason || 'Beitrag wurde von der Inhaltsprüfung abgelehnt.');
    }

    const latKey = Math.round(station.lat * 10000);
    const lngKey = Math.round(station.lng * 10000);
    const id = station.id ?? `cs-${latKey}-${lngKey}`;
    const createdAt = new Date().toISOString();

    const newStation: ChargingStation = {
      ...station,
      id,
      createdAt,
      syncStatus: 'local',
    };

    // Update LocalStorage cache immediately, avoiding duplicates by ID
    try {
      const saved = localStorage.getItem('der_wegweiser_stations');
      const custom: ChargingStation[] = saved ? JSON.parse(saved) : [];
      const existingIdx = custom.findIndex((s) => s.id === id);
      if (existingIdx >= 0) {
        custom[existingIdx] = { ...newStation, syncStatus: custom[existingIdx].syncStatus };
      } else {
        custom.push(newStation);
      }
      localStorage.setItem('der_wegweiser_stations', JSON.stringify(custom));
    } catch (e) {
      console.warn('Could not update local stations cache', e);
    }

    // Attempt to persist in Firestore without undefined values
    try {
      const docRef = doc(db, 'charging_stations', id);
      const docPayload = Object.fromEntries(
        Object.entries(newStation).filter(([_, v]) => v !== undefined)
      );
      await setDoc(docRef, docPayload);
      newStation.syncStatus = 'confirmed';
    } catch (error) {
      console.warn('Firestore addChargingStation failed, cached station locally:', error);
      newStation.syncStatus = 'local';
    }

    return newStation;
  }

  async getUserPreferences(userId: string): Promise<UserPreferences> {
    const consentRevision = ConsentService.getRevision();
    try {
      const docRef = doc(db, 'user_preferences', userId);
      const docSnap = await getDoc(docRef);
      if (docSnap.exists()) {
        const data = docSnap.data() as UserPreferences;
        if (ConsentService.hasValidConsent() && ConsentService.getRevision() === consentRevision) {
          localStorage.setItem(`pref_${userId}`, JSON.stringify(data));
        }
        return data;
      }
    } catch (error) {
      console.warn(`Firestore getUserPreferences failed for user ${userId}, falling back to LocalStorage:`, error);
    }

    // Fallback: Check LocalStorage cache
    const saved = localStorage.getItem(`pref_${userId}`);
    if (saved) {
      try {
        return JSON.parse(saved);
      } catch (e) {
        console.warn(`Could not parse local preferences cache for user ${userId}`, e);
      }
    }

    // Default configuration
    return {
      userId,
      bikeType: 'ebike',
      batteryCapacityWh: 500,
      batteryCurrentPercent: 80,
      preferredSurface: 'asphalt',
      maxElevationSlopePercent: 6,
      favoriteThemes: ['badesee', 'wald', 'panoramablick'],
      avoidSteepHills: true,
      unlimitedDemandActive: true,
    };
  }

  async saveUserPreferences(preferences: UserPreferences): Promise<void> {
    const userId = preferences.userId;
    // Update LocalStorage cache
    localStorage.setItem(`pref_${userId}`, JSON.stringify(preferences));

    // Persist in Firestore
    try {
      const docRef = doc(db, 'user_preferences', userId);
      await setDoc(docRef, preferences);
    } catch (error) {
      console.warn(`Firestore saveUserPreferences failed for user ${userId}, saved locally:`, error);
    }
  }

  async getUserMemoryPattern(userId: string): Promise<UserMemoryPattern> {
    const consentRevision = ConsentService.getRevision();
    try {
      const docRef = doc(db, 'user_memory_patterns', userId);
      const docSnap = await getDoc(docRef);
      if (docSnap.exists()) {
        const data = docSnap.data() as UserMemoryPattern;
        if (ConsentService.hasValidConsent() && ConsentService.getRevision() === consentRevision) {
          localStorage.setItem(`memory_${userId}`, JSON.stringify(data));
        }
        return data;
      }
    } catch (error) {
      console.warn(`Firestore getUserMemoryPattern failed for user ${userId}, falling back to LocalStorage:`, error);
    }

    // Fallback: Check LocalStorage cache
    const saved = localStorage.getItem(`memory_${userId}`);
    if (saved) {
      try {
        return JSON.parse(saved);
      } catch (e) {
        console.warn(`Could not parse local memory pattern cache for user ${userId}`, e);
      }
    }

    // Default configuration
    return {
      frequentDestinations: ['Badesee', 'Waldschänke'],
      preferredDistanceKm: 28,
      avoidedGradientsCount: 5,
      aiNotes: [
        'Bevorzugt flache Asphaltwege',
        'Fährt gerne nachmittags an Gewässern vorbei',
        'Vermeidet Anstiege > 6% Steigung'
      ]
    };
  }

  async updateUserMemoryPattern(userId: string, memory: Partial<UserMemoryPattern>): Promise<void> {
    const existing = await this.getUserMemoryPattern(userId);
    const updated = { ...existing, ...memory };

    // Update LocalStorage cache
    localStorage.setItem(`memory_${userId}`, JSON.stringify(updated));

    // Persist in Firestore
    try {
      const docRef = doc(db, 'user_memory_patterns', userId);
      await setDoc(docRef, updated);
    } catch (error) {
      console.warn(`Firestore updateUserMemoryPattern failed for user ${userId}, updated locally:`, error);
    }
  }

  async getTokenAccount(userId: string): Promise<TokenAccount> {
    // Ensure any sensitive token data is purged from LocalStorage if previously cached
    try {
      localStorage.removeItem(`tokens_${userId}`);
    } catch {
      // Ignore errors in environments where localStorage is unavailable
    }

    try {
      const docRef = doc(db, 'user_tokens', userId);
      const docSnap = await getDoc(docRef);
      if (docSnap.exists()) {
        const data = docSnap.data() as TokenAccount;
        this.tokenAccountsCache.set(userId, { ...data });
        return { ...data };
      }
      this.tokenAccountsCache.delete(userId);
    } catch (error) {
      console.warn(`Firestore getTokenAccount failed for user ${userId}, falling back to in-memory cache:`, error);
    }

    // A cached value is accepted only if it came from a prior server read.
    if (this.tokenAccountsCache.has(userId)) {
      return { ...this.tokenAccountsCache.get(userId)! };
    }

    // Fail closed: an absent account has no credits or unlimited entitlement.
    const defaultAccount: TokenAccount = {
      userId,
      balance: 0,
      lifetimeEarned: 0,
      unlimitedOnDemand: false,
    };
    this.tokenAccountsCache.set(userId, defaultAccount);
    return { ...defaultAccount };
  }

  async addTokens(userId: string, amount: number, reason: string): Promise<number> {
    void userId;
    void reason;
    if (!Number.isFinite(amount) || amount <= 0) throw new Error('Token reward amount must be positive.');
    throw new Error('Token rewards require a server-verified earning event; client-issued rewards are disabled.');
  }

  async deductToken(userId: string, amount: number): Promise<boolean> {
    void userId;
    void amount;
    // Spending must happen atomically in a trusted callable such as redeemVoucher.
    return false;
  }

  async saveRoute(userId: string, route: Route): Promise<string> {
    let localSaved = false;
    let localError: unknown;
    try {
      const saved: Route[] = JSON.parse(localStorage.getItem(`routes_${userId}`) || '[]');
      if (!Array.isArray(saved)) throw new Error('Ungültiger lokaler Routenbestand.');
      const merged = new Map(saved.map(item => [item.id, item])); merged.set(route.id, route);
      localStorage.setItem(`routes_${userId}`, JSON.stringify([...merged.values()])); localSaved = true;
    } catch (error) { localError = error; }
    try {
      await setDoc(doc(db, 'routes', route.id), { ...route, userId, savedAt: new Date().toISOString() });
    } catch (cloudError) {
      if (!localSaved) throw new AggregateError([localError, cloudError], 'Route konnte weder lokal noch in der Cloud gespeichert werden.');
    }
    return route.id;
  }

  async getSavedRoutes(userId: string): Promise<Route[]> {
    let local: Route[] = []; let localError: unknown;
    try {
      const value = JSON.parse(localStorage.getItem(`routes_${userId}`) || '[]');
      if (!Array.isArray(value)) throw new Error('Ungültiger lokaler Routenbestand.');
      local = value;
    } catch (error) { localError = error; }
    try {
      const result = await getDocs(query(collection(db, 'routes'), where('userId', '==', userId)));
      const merged = new Map(result.docs.map(item => { const route = item.data() as Route; return [route.id, route] as const; }));
      // Never replace offline-only routes with a smaller cloud response.
      local.forEach(route => merged.set(route.id, route));
      const routes = [...merged.values()];
      try { localStorage.setItem(`routes_${userId}`, JSON.stringify(routes)); } catch { /* The durable IndexedDB archive is independent of this compatibility cache. */ }
      return routes;
    } catch (cloudError) {
      if (localError) throw new AggregateError([localError, cloudError], 'Gespeicherte Routen konnten nicht gelesen werden.');
      return local;
    }
  }

  async addPartnerLead(lead: { businessName: string; email: string; plan: string; type: string }): Promise<void> {
    const id = `lead-${Date.now()}`;
    try {
      const docRef = doc(db, 'partner_leads', id);
      await setDoc(docRef, { ...lead, createdAt: new Date().toISOString() });
    } catch (e) {
      console.warn('Could not save partner lead to Firestore:', e);
    }
  }

  async reportContent(report: { contentType: 'station' | 'review' | 'route'; contentId: string; reason: string; reportedByUserId?: string }): Promise<void> {
    const reportId = `rep-${Date.now()}-${Math.random().toString(36).substring(2, 7)}`;
    const payload = {
      reportId,
      ...report,
      createdAt: new Date().toISOString(),
      status: 'pending',
    };

    try {
      const docRef = doc(db, 'content_reports', reportId);
      await setDoc(docRef, payload);
    } catch (e) {
      console.warn('Could not persist content report to Firestore, saving locally:', e);
      try {
        const existing = JSON.parse(localStorage.getItem('der_wegweiser_reports') || '[]');
        existing.push(payload);
        localStorage.setItem('der_wegweiser_reports', JSON.stringify(existing));
      } catch {
        // ignore
      }
    }
  }
}

export const dataRepository: IDataRepository & { addPartnerLead?: (lead: any) => Promise<void> } = new LocalAndFirestoreRepository();
