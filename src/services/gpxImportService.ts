import type { Route, Waypoint } from '../types/navigation';

export interface SanitizedGpxXml {
  sanitized: string;
  stripped: string[];
}

export const MAX_GPX_XML_LENGTH = 5_000_000;
const MAX_DECLARATIONS = 256;
const MAX_DECLARATION_LENGTH = 1_000_000;

/**
 * Entfernt XXE-relevante XML-Deklarationen (DOCTYPE, ENTITY, ELEMENT, ATTLIST)
 * bevor das Dokument geparst wird. Browsers DOMParser lädt externe Ressourcen
 * nicht nach, die Bereinigung ist dennoch eine Defense-in-Depth-Maßnahme gegen
 * XML External Entity Injection durch manipulierte GPX-Dateien.
 */
export function sanitizeGpxXml(xml: string): SanitizedGpxXml {
  if (xml.length > MAX_GPX_XML_LENGTH) {
    throw new Error(`GPX-Datei ist zu groß (maximal ${MAX_GPX_XML_LENGTH} Zeichen)`);
  }

  const stripped: string[] = [];
  const chunks: string[] = [];
  let outputStart = 0;
  let cursor = 0;

  while (cursor < xml.length - 1) {
    if (xml[cursor] !== '<' || xml[cursor + 1] !== '!') {
      cursor++;
      continue;
    }

    const declaration = readDeclaration(xml, cursor);
    if (!declaration) {
      cursor++;
      continue;
    }
    if (declaration.end - cursor > MAX_DECLARATION_LENGTH) {
      throw new Error('GPX-Deklaration ist zu lang');
    }
    if (stripped.length >= MAX_DECLARATIONS) {
      throw new Error(`GPX-Datei enthält zu viele Deklarationen (maximal ${MAX_DECLARATIONS})`);
    }

    chunks.push(xml.slice(outputStart, cursor));
    stripped.push(xml.slice(cursor, declaration.end));
    cursor = declaration.end;
    outputStart = cursor;
  }

  if (stripped.length === 0) return { sanitized: xml, stripped };
  chunks.push(xml.slice(outputStart));
  return { sanitized: chunks.join(''), stripped };
}

function startsWithIgnoreCase(value: string, start: number, expected: string): boolean {
  if (start + expected.length > value.length) return false;
  for (let i = 0; i < expected.length; i++) {
    const actual = value.charCodeAt(start + i);
    const wanted = expected.charCodeAt(i);
    if ((actual | 32) !== (wanted | 32)) return false;
  }
  return true;
}

function readDeclaration(xml: string, start: number): { end: number } | null {
  const keywords = ['<!DOCTYPE', '<!ENTITY', '<!ELEMENT', '<!ATTLIST'];
  const keyword = keywords.find((candidate) => startsWithIgnoreCase(xml, start, candidate));
  if (!keyword) return null;

  let bracketDepth = 0;
  let quote: string | null = null;
  for (let cursor = start + keyword.length; cursor < xml.length; cursor++) {
    const ch = xml[cursor];
    if (quote) {
      if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") {
      quote = ch;
    } else if (keyword === '<!DOCTYPE' && ch === '[') {
      bracketDepth++;
    } else if (keyword === '<!DOCTYPE' && ch === ']') {
      bracketDepth = Math.max(0, bracketDepth - 1);
    } else if (ch === '>' && bracketDepth === 0) {
      return { end: cursor + 1 };
    }
  }
  return { end: xml.length };
}

function haversineDistanceM(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371000;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLon = ((lon2 - lon1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos((lat1 * Math.PI) / 180) * Math.cos((lat2 * Math.PI) / 180) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return R * c;
}

export class GpxImportService {
  /**
   * Parses standard GPX 1.0 / 1.1 XML string and converts it into a full Der Wegweiser Route.
   */
  public static parseGpx(gpxString: string, fileName?: string): Route {
    const { sanitized } = sanitizeGpxXml(gpxString);
    const parser = new DOMParser();
    const xmlDoc = parser.parseFromString(sanitized, 'text/xml');

    // Check for parse errors
    const parseError = xmlDoc.getElementsByTagName('parsererror');
    if (parseError.length > 0) {
      throw new Error('Ungültiges GPX-Dateiformat');
    }

    // Extract title
    const nameEl = xmlDoc.getElementsByTagName('name')[0];
    const title = nameEl && nameEl.textContent
      ? nameEl.textContent.trim()
      : fileName
      ? fileName.replace(/\.gpx$/i, '')
      : 'Importierte E-Bike Tour';

    // Extract track points (<trkpt> or <rtept> or <wpt>)
    let ptElements = Array.from(xmlDoc.getElementsByTagName('trkpt'));
    if (ptElements.length === 0) {
      ptElements = Array.from(xmlDoc.getElementsByTagName('rtept'));
    }
    if (ptElements.length === 0) {
      ptElements = Array.from(xmlDoc.getElementsByTagName('wpt'));
    }

    if (ptElements.length < 2) {
      throw new Error('Die GPX-Datei enthält zu wenige Wegpunkte (<2)');
    }

    const pathCoordinates: [number, number][] = [];
    const elevations: (number | null)[] = [];
    let totalDistanceM = 0;
    let totalElevationGainM = 0;
    let hasElevation = false;

    ptElements.forEach((el) => {
      const latRaw = el.getAttribute('lat');
      const lonRaw = el.getAttribute('lon');
      const lat = latRaw === null ? Number.NaN : Number(latRaw);
      const lon = lonRaw === null ? Number.NaN : Number(lonRaw);

      if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
        throw new Error('Ungültige Koordinaten im GPX-Track.');
      }

      pathCoordinates.push([lat, lon]);

      // Elevation is optional; never invent a default height.
      const eleNode = el.getElementsByTagName('ele')[0];
      const eleRaw = eleNode?.textContent?.trim();
      const parsedEle = eleRaw ? Number(eleRaw) : Number.NaN;
      const ele = Number.isFinite(parsedEle) ? parsedEle : null;
      if (ele !== null) hasElevation = true;
      elevations.push(ele);

      if (pathCoordinates.length > 1) {
        const prev = pathCoordinates[pathCoordinates.length - 2];
        const dist = haversineDistanceM(prev[0], prev[1], lat, lon);
        totalDistanceM += dist;

        const prevEle = elevations[elevations.length - 2];
        if (ele !== null && prevEle !== null && ele > prevEle) {
          totalElevationGainM += ele - prevEle;
        }
      }
    });

    const distanceKm = +(totalDistanceM / 1000).toFixed(1);
    const elevationGainM = hasElevation ? Math.round(totalElevationGainM) : null;

    const waypoints: Waypoint[] = [];
    if (pathCoordinates.length > 0) {
      waypoints.push({
        id: 'wp-start',
        lat: pathCoordinates[0][0],
        lng: pathCoordinates[0][1],
        name: 'Startpunkt',
        category: 'start',
      });

      const endIdx = pathCoordinates.length - 1;
      waypoints.push({
        id: 'wp-end',
        lat: pathCoordinates[endIdx][0],
        lng: pathCoordinates[endIdx][1],
        name: 'Zielort',
        category: 'end',
      });
    }

    const summary = elevationGainM !== null
      ? `GPX-Track • ${distanceKm} km • ${elevationGainM} m Höhenmeter`
      : `GPX-Track • ${distanceKm} km`;

    return {
      id: `imported-gpx-${Date.now()}`,
      title,
      summary,
      aiStory: `Importierte E-Bike Tour mit ${pathCoordinates.length} Trackpunkten.`,
      distanceKm,
      elevationGainM,
      estimatedTimeMin: null,
      estimatedBatteryConsumptionWh: null,
      isBatterySafe: null,
      surfaceBreakdown: null,
      waypoints,
      pathCoordinates,
      chargingStopsOnRoute: [],
    };
  }

  /**
  * Reads a File object from file picker / drag & drop and returns a Route.
  */
  public static async parseGpxFile(file: File): Promise<Route> {
    if (file.size > MAX_GPX_XML_LENGTH) {
      throw new Error(`GPX-Datei ist zu groß (maximal ${MAX_GPX_XML_LENGTH} Zeichen)`);
    }
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = (event) => {
        try {
          const content = event.target?.result as string;
          const route = this.parseGpx(content, file.name);
          resolve(route);
        } catch (err) {
          reject(err);
        }
      };
      reader.onerror = () => reject(new Error('Fehler beim Lesen der GPX-Datei'));
      reader.readAsText(file);
    });
  }
}
