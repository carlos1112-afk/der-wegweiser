import React, { useState, useEffect } from 'react';
import { Trophy, Download, Share2, Sparkles, CheckCircle2, X } from 'lucide-react';
import type { RideSummary } from '../../services/gpxRecorderService';
import { SpatialTelemetrySanitizerService } from '../../services/spatialTelemetrySanitizerService';
import { SoundFxService } from '../../services/soundFxService';
import { AdMobService } from '../../services/adMobService';

interface RideSummaryModalProps {
  isOpen: boolean;
  onClose: () => void;
  summary: RideSummary;
}

export const RideSummaryModal: React.FC<RideSummaryModalProps> = ({
  isOpen,
  onClose, summary,
}) => {
  const [downloaded, setDownloaded] = useState(false);

  useEffect(() => {
    if (isOpen) {
      AdMobService.showInterstitial().catch(() => undefined);
    }
  }, [isOpen]);

  if (!isOpen) return null;

  const handleDownload = () => {
    SoundFxService.playClick();
    const url = URL.createObjectURL(new Blob([summary.gpxXmlString], { type: 'application/gpx+xml' }));
    const anchor = document.createElement('a'); anchor.href = url; anchor.download = `wegweiser_tour_${Math.round(summary.distanceKm)}km.gpx`; anchor.click(); URL.revokeObjectURL(url);
    setDownloaded(true);
  };

  const handleShare = async () => {
    SoundFxService.playClick();
    const file = new File([summary.gpxXmlString], `wegweiser_tour_${Math.round(summary.distanceKm)}km.gpx`, { type: 'application/gpx+xml' });
    if (navigator.canShare?.({ files: [file] })) {
      try {
        await navigator.share({ files: [file], title: 'Meine aufgezeichnete Tour' });
      } catch {
        // User canceled the share sheet; nothing to do.
      }
    } else handleDownload();
  };

  const handleFinish = async () => {
    SoundFxService.playSuccessChime();

    // Anonymously sanitize and merge navigational intelligence into collective map
    if (summary.coordinates && summary.coordinates.length > 0) {
      await SpatialTelemetrySanitizerService.sanitizeAndMergeTrack(
        summary.coordinates,
        summary.elevationGainM,
        summary.distanceKm,
        summary.energyWhUsed
      );
    }

    onClose();
  };

  const formatTime = (secs: number) => {
    const hrs = Math.floor(secs / 3600);
    const mins = Math.floor((secs % 3600) / 60);
    const s = secs % 60;
    if (hrs > 0) {
      return `${hrs}h ${mins}m ${s}s`;
    }
    return `${mins}m ${s}s`;
  };

  return (
    <div
      style={{
        position: 'fixed',
        inset: 0,
        backgroundColor: 'rgba(24, 24, 24, 0.9)',
        backdropFilter: 'blur(16px)',
        zIndex: 2300,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '16px',
      }}
    >
      <div
        className="glass-panel"
        style={{
          width: '100%',
          maxWidth: '560px',
          padding: '28px',
          borderRadius: '24px',
          border: '1px solid var(--accent-neon-green)',
          boxShadow: 'var(--glow-green)',
          display: 'flex',
          flexDirection: 'column',
          gap: '20px',
        }}
      >
        {/* Header */}
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }} className="glow-text-green">
            <Trophy size={28} />
            <div>
              <h3 style={{ fontSize: '1.25rem', fontWeight: 'bold', letterSpacing: '0.5px' }}>
                FAHRT ERFOLGREICH BEENDET!
              </h3>
              <p style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>
                Hier ist deine E-Bike Touren-Auswertung mit voller Telemetrie
              </p>
            </div>
          </div>
          <button
            onClick={handleFinish}
            style={{ background: 'none', border: 'none', color: '#8a99ad', cursor: 'pointer', fontSize: '1.3rem' }}
          >
            <X size={22} />
          </button>
        </div>

        {/* Stationary Warning if no movement detected */}
        {summary.distanceKm === 0 && (
          <div
            style={{
              padding: '12px 16px',
              backgroundColor: 'rgba(255, 183, 0, 0.15)',
              borderRadius: '12px',
              border: '1px solid var(--accent-gold)',
              fontSize: '0.85rem',
              color: 'var(--accent-gold)',
              fontWeight: 'bold',
            }}
          >
            ⚠️ Keine Bewegung nachgewiesen. Aufzeichnung wird im Archiv entsprechend gekennzeichnet.
          </div>
        )}

        {/* GPS data is client generated and currently has no server verification path for token rewards. */}
        <div
          style={{
            padding: '14px 18px',
            backgroundColor: 'rgba(255, 183, 0, 0.12)',
            borderRadius: '14px',
            border: '1px solid var(--accent-gold)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
            <Sparkles size={24} className="glow-text-gold" />
            <div>
              <div style={{ fontWeight: 'bold', fontSize: '0.95rem', color: '#fff' }}>
                Für aufgezeichnete Fahrten werden derzeit keine Tokens gutgeschrieben.
              </div>
            </div>
          </div>

        </div>

        {/* Key Metrics Grid */}
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '10px' }}>
          <div className="glass-panel" style={{ padding: '12px', textAlign: 'center', borderRadius: '12px' }}>
            <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>Gesamtdistanz</div>
            <div style={{ fontSize: '1.4rem', fontWeight: 'bold', color: 'var(--accent-cyan)' }}>
              {summary.distanceKm} <span style={{ fontSize: '0.8rem' }}>km</span>
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '12px', textAlign: 'center', borderRadius: '12px' }}>
            <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>Fahrzeit</div>
            <div style={{ fontSize: '1.1rem', fontWeight: 'bold', color: '#fff', marginTop: '4px' }}>
              {formatTime(summary.durationSeconds)}
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '12px', textAlign: 'center', borderRadius: '12px' }}>
            <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>Ø Geschwindigkeit</div>
            <div style={{ fontSize: '1.4rem', fontWeight: 'bold', color: '#fff' }}>
              {summary.avgSpeedKmH} <span style={{ fontSize: '0.8rem' }}>km/h</span>
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '12px', textAlign: 'center', borderRadius: '12px' }}>
            <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>Höhenmeter</div>
            <div style={{ fontSize: '1.2rem', fontWeight: 'bold', color: 'var(--accent-neon-green)' }}>
              +{summary.elevationGainM} m
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '12px', textAlign: 'center', borderRadius: '12px' }}>
            <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>Akku-Energie</div>
            <div style={{ fontSize: '1.2rem', fontWeight: 'bold', color: '#ffb700' }}>
              {summary.energyWhUsed > 0 ? `~${summary.energyWhUsed} Wh` : 'unbekannt'}
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '12px', textAlign: 'center', borderRadius: '12px' }}>
            <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>Track-Punkte</div>
            <div style={{ fontSize: '1.2rem', fontWeight: 'bold', color: '#fff' }}>
              {summary.trackPointsCount}
            </div>
          </div>
        </div>

        {/* Actions */}
        <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap' }}>
          <button
            onClick={handleDownload}
            className="btn-cyberpunk"
            style={{ flex: 1, padding: '12px', justifyContent: 'center', fontSize: '0.85rem' }}
          >
            <Download size={16} /> {downloaded ? 'GPX Gespeichert ✓' : 'GPX Herunterladen'}
          </button>

          <button
            onClick={handleShare}
            className="btn-cyberpunk btn-gold"
            style={{ flex: 1, padding: '12px', justifyContent: 'center', fontSize: '0.85rem' }}
          >
            <Share2 size={16} /> Strava / Komoot Export
          </button>
        </div>

        <button
          onClick={handleFinish}
          className="btn-cyberpunk"
          style={{ padding: '12px', justifyContent: 'center', width: '100%', borderColor: 'var(--accent-neon-green)', color: 'var(--accent-neon-green)' }}
        >
          <CheckCircle2 size={16} /> Tour abschließen
        </button>
      </div>
    </div>
  );
};
