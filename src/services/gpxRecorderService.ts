import type { LiveBikeTelemetry } from '../types/navigation';
import { ConsentService } from './consentService';

export interface GpxTrackPoint {
  lat: number;
  lng: number;
  altitude: number | null;
  speedKmH: number;
  cadenceRpm: number;
  riderPowerWatts: number;
  motorPowerWatts: number;
  batterySoC: number | null;
  timestamp: string; // ISO 8601
}

export interface RideSummary {
  distanceKm: number;
  durationSeconds: number;
  avgSpeedKmH: number;
  maxSpeedKmH: number;
  elevationGainM: number;
  energyWhUsed: number;
  trackPointsCount: number;
  coordinates: [number, number][];
  gpxXmlString: string;
}

function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371000;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLon = ((lon2 - lon1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos((lat1 * Math.PI) / 180) * Math.cos((lat2 * Math.PI) / 180) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return R * c;
}

export class GpxRecorderService {
  private static isRecording = false;
  private static manualPaused = false;
  private static autoPaused = false;
  private static totalDistanceM = 0;
  private static recordedPoints: GpxTrackPoint[] = [];
  private static initialBatteryWhRemaining: number | null = null;
  private static lastBatteryWhRemaining: number | null = null;
  private static idleSecondsCount = 0;

  public static startRecording(initialBatteryPercent: number | null = null): void {
    void initialBatteryPercent;
    this.isRecording = true;
    this.manualPaused = false;
    this.autoPaused = false;
    this.totalDistanceM = 0;
    this.recordedPoints = [];
    this.initialBatteryWhRemaining = null;
    this.lastBatteryWhRemaining = null;
    this.idleSecondsCount = 0;
  }

  public static pauseRecording(): void {
    this.manualPaused = true;
  }

  public static resumeRecording(): void {
    this.manualPaused = false;
    this.autoPaused = false;
    this.idleSecondsCount = 0;
  }

  public static togglePause(): boolean {
    if (this.manualPaused) {
      this.manualPaused = false;
      this.autoPaused = false;
      this.idleSecondsCount = 0;
    } else if (this.autoPaused) {
      this.autoPaused = false;
      this.idleSecondsCount = 0;
    } else {
      this.manualPaused = true;
    }
    return this.manualPaused || this.autoPaused;
  }

  /** Stop recording and erase all retained track data. */
  public static reset(): void {
    this.isRecording = false;
    this.manualPaused = false;
    this.autoPaused = false;
    this.totalDistanceM = 0;
    this.recordedPoints = [];
    this.initialBatteryWhRemaining = null;
    this.lastBatteryWhRemaining = null;
    this.idleSecondsCount = 0;
  }

  private static computeElapsedSeconds(): number {
    if (this.recordedPoints.length < 2) return 0;
    const first = Date.parse(this.recordedPoints[0].timestamp);
    const last = Date.parse(this.recordedPoints[this.recordedPoints.length - 1].timestamp);
    if (!Number.isFinite(first) || !Number.isFinite(last) || last < first) return 0;
    return Math.round((last - first) / 1000);
  }

  public static getStatus() {
    return {
      isRecording: this.isRecording,
      isPaused: this.manualPaused || this.autoPaused,
      isManualPaused: this.manualPaused,
      isAutoPaused: this.autoPaused,
      elapsedSeconds: this.computeElapsedSeconds(),
      distanceKm: +(this.totalDistanceM / 1000).toFixed(2),
      pointsCount: this.recordedPoints.length,
    };
  }

  /**
   * Adds a new GPS + BLE Telemetry sample to the active recording.
   */
  public static addPoint(
    location: { lat: number; lng: number; altitude?: number | null; speed?: number | null },
    telemetry: LiveBikeTelemetry
  ): void {
    if (!this.isRecording) return;

    const speedKmH = location.speed !== null && location.speed !== undefined
      ? +(location.speed * 3.6).toFixed(1)
      : telemetry.speedKmH || 0;

    // Auto-Pause check: If standing still (< 1.5 km/h) for > 5 seconds
    if (speedKmH < 1.5) {
      this.idleSecondsCount += 1;
      if (this.idleSecondsCount >= 5) this.autoPaused = true;
    } else {
      this.idleSecondsCount = 0;
      if (!this.manualPaused) this.autoPaused = false;
    }

    if (this.manualPaused || this.autoPaused) return;

    if (typeof telemetry.batteryWhRemaining === 'number' && Number.isFinite(telemetry.batteryWhRemaining)) {
      if (this.initialBatteryWhRemaining === null) this.initialBatteryWhRemaining = telemetry.batteryWhRemaining;
      this.lastBatteryWhRemaining = telemetry.batteryWhRemaining;
    }

    // Calculate distance delta from last point
    if (this.recordedPoints.length > 0) {
      const last = this.recordedPoints[this.recordedPoints.length - 1];
      const deltaM = haversineMeters(last.lat, last.lng, location.lat, location.lng);
      if (deltaM > 0.5 && deltaM < 200) {
        this.totalDistanceM += deltaM;
      }
    }

    const point: GpxTrackPoint = {
      lat: location.lat,
      lng: location.lng,
      altitude: typeof location.altitude === 'number' && Number.isFinite(location.altitude) ? location.altitude : null,
      speedKmH,
      cadenceRpm: telemetry.cadenceRpm || 0,
      riderPowerWatts: telemetry.riderPowerWatts || 0,
      motorPowerWatts: telemetry.motorPowerWatts || 0,
      batterySoC: telemetry.batteryPercent,
      timestamp: new Date().toISOString(),
    };

    this.recordedPoints.push(point);
  }

  /**
   * Stops recording and produces a full RideSummary with GPX XML.
   */
  public static stopRecording(): RideSummary {
    this.isRecording = false;
    this.manualPaused = false;
    this.autoPaused = false;

    return this.getSummary();
  }

  /** Snapshot without stopping: permits durable checkpoints during a ride. */
  public static getSummary(): RideSummary {
    const distanceKm = +(this.totalDistanceM / 1000).toFixed(2);
    const durationSeconds = this.computeElapsedSeconds();
    
    let maxSpeed = 0;
    let speedSum = 0;
    let elevGain = 0;
    let previousAltitude: number | null = null;

    this.recordedPoints.forEach((p) => {
      if (p.speedKmH > maxSpeed) maxSpeed = p.speedKmH;
      speedSum += p.speedKmH;
      if (p.altitude !== null) {
        if (previousAltitude !== null && p.altitude > previousAltitude) {
          elevGain += p.altitude - previousAltitude;
        }
        previousAltitude = p.altitude;
      }
    });

    const avgSpeed = this.recordedPoints.length > 0 ? +(speedSum / this.recordedPoints.length).toFixed(1) : 0;
    // Energy is only reported from measured remaining Wh, never from an assumed battery capacity.
    const energyWhUsed = (this.initialBatteryWhRemaining !== null && this.lastBatteryWhRemaining !== null)
      ? Math.max(0, Math.round(this.initialBatteryWhRemaining - this.lastBatteryWhRemaining))
      : 0;

    const gpxXmlString = this.generateGpxXml();
    const coordinates: [number, number][] = this.recordedPoints.map((p) => [p.lat, p.lng]);

    return {
      distanceKm,
      durationSeconds,
      avgSpeedKmH: avgSpeed,
      maxSpeedKmH: Math.round(maxSpeed),
      elevationGainM: Math.round(elevGain),
      energyWhUsed,
      trackPointsCount: this.recordedPoints.length,
      coordinates,
      gpxXmlString,
    };
  }

  /**
   * Generates standard GPX 1.1 XML string with Garmin/Strava track extensions.
   */
  public static generateGpxXml(rideTitle: string = 'Der Wegweiser E-Bike Tour'): string {
    const timeStr = new Date().toISOString();
    const escapedTitle = rideTitle
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&apos;');

    let trkptsXml = '';
    this.recordedPoints.forEach((p) => {
      const eleXml = p.altitude !== null ? `\n        <ele>${p.altitude.toFixed(1)}</ele>` : '';
      const socXml = p.batterySoC !== null ? `\n            <gpxtpx:soc>${p.batterySoC}</gpxtpx:soc>` : '';
      trkptsXml += `
      <trkpt lat="${p.lat.toFixed(6)}" lon="${p.lng.toFixed(6)}">${eleXml}
        <time>${p.timestamp}</time>
        <extensions>
          <gpxtpx:TrackPointExtension xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">
            <gpxtpx:cad>${p.cadenceRpm}</gpxtpx:cad>
            <gpxtpx:power>${p.riderPowerWatts}</gpxtpx:power>
            <gpxtpx:motor_power>${p.motorPowerWatts}</gpxtpx:motor_power>${socXml}
            <gpxtpx:speed>${(p.speedKmH / 3.6).toFixed(2)}</gpxtpx:speed>
          </gpxtpx:TrackPointExtension>
        </extensions>
      </trkpt>`;
    });

    return `<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="Der Wegweiser — Autonomous E-Bike Co-Pilot" xmlns="http://www.topografix.com/GPX/1/1" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd">
  <metadata>
    <name>${escapedTitle}</name>
    <time>${timeStr}</time>
  </metadata>
  <trk>
    <name>${escapedTitle}</name>
    <type>Cycling</type>
    <trkseg>
      ${trkptsXml}
    </trkseg>
  </trk>
</gpx>`;
  }

  public static downloadGpxFile(filename: string = 'der_wegweiser_tour.gpx'): void {
    if (!ConsentService.hasValidConsent()) return;
    const xml = this.generateGpxXml();
    const blob = new Blob([xml], { type: 'application/gpx+xml;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  }

  public static async shareGpxTrack(filename: string = 'der_wegweiser_tour.gpx'): Promise<boolean> {
    if (!ConsentService.hasValidConsent()) return false;
    const xml = this.generateGpxXml();
    const file = new File([xml], filename, { type: 'application/gpx+xml' });

    if (navigator.canShare && navigator.canShare({ files: [file] })) {
      try {
        await navigator.share({
          files: [file],
          title: 'Der Wegweiser E-Bike Tour (GPX)',
          text: 'Hier ist meine aufgezeichnete E-Bike Tour mit voller Telemetrie.',
        });
        return true;
      } catch (e) {
        console.warn('[GpxRecorder] Share canceled or failed:', e);
      }
    }

    // Fallback: regular download
    this.downloadGpxFile(filename);
    return true;
  }
}

ConsentService.onChange((flags) => {
  if (flags === null) GpxRecorderService.reset();
});
