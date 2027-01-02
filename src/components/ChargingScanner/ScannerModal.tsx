import { useState } from 'react';
import confetti from 'canvas-confetti';
import { Camera, Zap, Sparkles, Award } from 'lucide-react';
import type { PlugType, ChargingStation } from '../../types/navigation';
import { AiAssistantService } from '../../services/aiAssistantService';
import { UserIdentity } from '../../services/userIdentity';

interface ScannerModalProps {
  userLocation: { lat: number; lng: number; observedAt?: number | null };
  onStationAdded: (station: Omit<ChargingStation, 'id' | 'createdAt'>) => void;
  onClose: () => void;
}

export const ScannerModal: React.FC<ScannerModalProps> = ({ userLocation, onStationAdded, onClose }) => {
  const [stationName, setStationName] = useState('');
  const [plugType, setPlugType] = useState<PlugType>('unknown');
  const [isWeatherproof, setIsWeatherproof] = useState(true);
  const [isFree, setIsFree] = useState(true);
  const [openingHoursInput, setOpeningHoursInput] = useState('');
  const [hasStand, setHasStand] = useState(false);
  const [hasWc, setHasWc] = useState(false);
  const [photoCaptured, setPhotoCaptured] = useState<string | null>(null);
  const [isScanning, setIsScanning] = useState(false);
  const [scanNotice, setScanNotice] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitStatus, setSubmitStatus] = useState<'idle' | 'submitting' | 'confirmed' | 'local' | 'rejected'>('idle');
  const [submitError, setSubmitError] = useState<string | null>(null);

  // Trigger Sound Effect ("KATSCHINGG!")
  const playKatchingSound = () => {
    try {
      const audioCtx = new (window.AudioContext || (window as any).webkitAudioContext)();
      const osc = audioCtx.createOscillator();
      const gain = audioCtx.createGain();
      osc.type = 'triangle';
      osc.frequency.setValueAtTime(587.33, audioCtx.currentTime); // D5
      osc.frequency.exponentialRampToValueAtTime(880, audioCtx.currentTime + 0.15); // A5
      gain.gain.setValueAtTime(0.3, audioCtx.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.01, audioCtx.currentTime + 0.4);
      osc.connect(gain);
      gain.connect(audioCtx.destination);
      osc.start();
      osc.stop(audioCtx.currentTime + 0.4);
    } catch (e) {
      console.log('AudioContext sound effect playback', e);
    }
  };

  const handlePhotoCapture = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;

    setIsScanning(true);

    const reader = new FileReader();
    reader.onloadend = async () => {
      const base64 = reader.result as string;
      setPhotoCaptured(base64);

      try {
        setScanNotice(null);
        const result = await AiAssistantService.analyzeChargingStationPhoto(base64);
        setPlugType(result.plugType);
      } catch (error) {
        console.error('Gemini Vision Analysis failed:', error);
        setScanNotice('Automatische Foto-Erkennung ist derzeit nicht verfügbar. Bitte den Steckertyp manuell wählen.');
      } finally {
        setIsScanning(false);
      }
    };
    reader.readAsDataURL(file);
  };

  const handleSubmit = async () => {
    const nameTrimmed = stationName.trim();
    if (!nameTrimmed) {
      setSubmitError('Bitte gib einen Namen für die Ladesäule ein.');
      return;
    }
    if (typeof userLocation.lat !== 'number' || typeof userLocation.lng !== 'number' || isNaN(userLocation.lat) || isNaN(userLocation.lng) || userLocation.observedAt === null) {
      setSubmitError('Kein aktueller GPS-Standort für die Ladesäule vorhanden. Bitte Standortfreigabe prüfen.');
      return;
    }
    if (isSubmitting) return;

    setSubmitError(null);
    setIsSubmitting(true);
    setSubmitStatus('submitting');

    const amenities: string[] = [];
    if (hasStand) amenities.push('Fahrradständer');
    if (hasWc) amenities.push('WC');

    // Build payload without any undefined properties
    const stationPayload: Omit<ChargingStation, 'id' | 'createdAt'> = {
      name: nameTrimmed,
      lat: userLocation.lat,
      lng: userLocation.lng,
      plugType,
      isWeatherproof,
      isFree,
      openingHours: openingHoursInput.trim() || 'unbekannt',
      nearbyAmenities: amenities,
      verifiedByCount: 1,
      createdByUserId: UserIdentity.getUserId(),
      isVerifiedBikeInfrastructure: true,
      syncStatus: 'pending',
    };

    // Das Foto dient nur der lokalen Vorschau; Base64-Daten werden nicht in das Firestore-Dokument geschrieben.

    try {
      const result = await onStationAdded(stationPayload) as unknown as ChargingStation | void;
      const finalStatus = (result && (result as ChargingStation).syncStatus) === 'local' ? 'local' : 'confirmed';
      setSubmitStatus(finalStatus);
    } catch (error: any) {
      console.error('[ScannerModal] Station konnte nicht gespeichert werden:', error);
      setSubmitStatus('rejected');
      setSubmitError(error?.message || 'Der Stationsbeitrag konnte nicht gespeichert werden. Bitte prüfe die Angaben.');
      setIsSubmitting(false);
      return;
    }

    setIsSubmitting(false);

    // Play "KATSCHINGG!" sound & launch confetti
    playKatchingSound();
    confetti({
      particleCount: 80,
      spread: 70,
      origin: { y: 0.6 },
      colors: ['#00E6A3', '#00ff66', '#ffb700']
    });

    setTimeout(() => {
      onClose();
    }, 1800);
  };

  return (
    <div
      style={{
        position: 'fixed',
        top: 0,
        left: 0,
        right: 0,
        bottom: 0,
        backgroundColor: 'rgba(20, 20, 20, 0.85)',
        backdropFilter: 'blur(10px)',
        zIndex: 2000,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '20px',
      }}
    >
      <div
        className="glass-panel"
        style={{
          maxWidth: '520px',
          width: '100%',
          padding: '24px',
          border: '1px solid var(--accent-neon-green)',
          boxShadow: 'var(--glow-green)',
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '16px' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }} className="glow-text-green">
            <Zap size={20} />
            <h3 style={{ fontSize: '1.2rem', fontWeight: 'bold' }}>LADESÄULE ERFASSEN</h3>
          </div>
          <button onClick={onClose} style={{ background: 'none', border: 'none', color: '#8a99ad', cursor: 'pointer', fontSize: '1.2rem' }}>
            ✕
          </button>
        </div>

        {/* Tokens Celebration Modal State */}
        {submitStatus === 'confirmed' || submitStatus === 'local' ? (
          <div style={{ textAlign: 'center', padding: '30px 10px' }}>
            <Award size={64} className="glow-text-gold" style={{ margin: '0 auto 16px' }} />
            <h2 className="glow-text-gold" style={{ fontSize: '1.8rem', fontWeight: 'bold', marginBottom: '8px' }}>
              KATSCHINGG!!
            </h2>
            <p style={{ fontSize: '1.2rem', color: 'var(--accent-neon-green)', fontWeight: 'bold' }}>
              Stationsbeitrag gespeichert
            </p>
            <div style={{ marginTop: '12px' }}>
              <span
                style={{
                  display: 'inline-block',
                  padding: '6px 14px',
                  borderRadius: '20px',
                  fontSize: '0.85rem',
                  fontWeight: 'bold',
                  backgroundColor: submitStatus === 'confirmed' ? 'rgba(0, 255, 102, 0.2)' : 'rgba(255, 183, 0, 0.2)',
                  color: submitStatus === 'confirmed' ? 'var(--accent-neon-green)' : 'var(--accent-gold)',
                  border: `1px solid ${submitStatus === 'confirmed' ? 'var(--accent-neon-green)' : 'var(--accent-gold)'}`,
                }}
              >
                {submitStatus === 'confirmed' ? '✓ Serverseitig bestätigt' : '⏳ Lokal gespeichert (wartet auf Sync)'}
              </span>
            </div>
            <p style={{ color: 'var(--text-muted)', fontSize: '0.9rem', marginTop: '12px' }}>
              Danke für deinen Beitrag zur E-Bike Infrastruktur!
            </p>
          </div>
        ) : (
          <>
            {/* 5 Essential Questions Form */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: '14px', marginBottom: '20px' }}>
              <div>
                <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>
                  1. Name der Ladesäule / Ort *
                </label>
                <input
                  type="text"
                  placeholder="z.B. Ladesäule Gasthof Lindengarten"
                  value={stationName}
                  onChange={(e) => setStationName(e.target.value)}
                  disabled={isSubmitting}
                  style={{
                    width: '100%',
                    padding: '10px 14px',
                    backgroundColor: 'rgba(28, 28, 28, 0.8)',
                    border: '1px solid var(--border-glass)',
                    borderRadius: '8px',
                    color: '#fff',
                    outline: 'none',
                  }}
                />
              </div>

              {/* Photo Capture & Gemini Vision Analysis */}
              <div>
                <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '6px' }}>
                  2. Foto der Ladesäule aufnehmen (optional)
                </label>
                <div
                  style={{
                    position: 'relative',
                    height: '120px',
                    borderRadius: '12px',
                    border: '2px dashed var(--accent-neon-green)',
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justifyContent: 'center',
                    overflow: 'hidden',
                    backgroundColor: 'rgba(0, 255, 102, 0.05)',
                  }}
                >
                  {photoCaptured ? (
                    <img src={photoCaptured} alt="Captured charger" style={{ width: '100%', height: '100%', objectFit: 'cover' }} />
                  ) : (
                    <label
                      className="btn-cyberpunk"
                      style={{
                        borderColor: 'var(--accent-neon-green)',
                        color: 'var(--accent-neon-green)',
                        cursor: 'pointer',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '8px',
                        padding: '10px 16px',
                        borderRadius: '8px',
                      }}
                    >
                      <Camera size={18} /> Foto aufnehmen & scannen
                      <input
                        type="file"
                        accept="image/*"
                        capture="environment"
                        onChange={handlePhotoCapture}
                        disabled={isSubmitting}
                        style={{ display: 'none' }}
                      />
                    </label>
                  )}

                  {isScanning && (
                    <div className="scanner-line" />
                  )}
                </div>
              </div>

              {scanNotice && (
                <div role="status" style={{ padding: '8px 12px', borderRadius: '8px', backgroundColor: 'rgba(255, 183, 0, 0.12)', border: '1px solid var(--accent-gold)', color: 'var(--accent-gold)', fontSize: '0.8rem' }}>
                  {scanNotice}
                </div>
              )}

              {/* Plug Type Selector */}
              <div>
                <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>
                  3. Steckertyp
                </label>
                <select
                  value={plugType}
                  onChange={(e) => setPlugType(e.target.value as PlugType)}
                  disabled={isSubmitting}
                  style={{
                    width: '100%',
                    padding: '10px 14px',
                    backgroundColor: 'rgba(28, 28, 28, 0.8)',
                    border: '1px solid var(--border-glass)',
                    borderRadius: '8px',
                    color: '#fff',
                  }}
                >
                  <option value="schuko_230v">230V Schuko Steckdose</option>
                  <option value="bosch">Bosch Fast Charger</option>
                  <option value="bike_energy">BikeEnergy System</option>
                  <option value="shimano">Shimano Steps</option>
                  <option value="unknown">Unbekannt / Bitte Stecker fotografieren</option>
                </select>
              </div>

              {/* Weatherproof & Price Toggles */}
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
                <div>
                  <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>
                    4. Überdacht?
                  </label>
                  <button
                    type="button"
                    onClick={() => setIsWeatherproof(!isWeatherproof)}
                    disabled={isSubmitting}
                    style={{
                      width: '100%',
                      padding: '8px',
                      borderRadius: '6px',
                      border: '1px solid var(--border-glass)',
                      backgroundColor: isWeatherproof ? 'rgba(0, 255, 102, 0.2)' : 'transparent',
                      color: isWeatherproof ? 'var(--accent-neon-green)' : 'var(--text-muted)',
                      cursor: 'pointer',
                    }}
                  >
                    {isWeatherproof ? 'Ja (Überdacht)' : 'Nein (Freiluft)'}
                  </button>
                </div>

                <div>
                  <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>
                    5. Kostenlos?
                  </label>
                  <button
                    type="button"
                    onClick={() => setIsFree(!isFree)}
                    disabled={isSubmitting}
                    style={{
                      width: '100%',
                      padding: '8px',
                      borderRadius: '6px',
                      border: '1px solid var(--border-glass)',
                      backgroundColor: isFree ? 'rgba(0, 230, 163, 0.2)' : 'transparent',
                      color: isFree ? 'var(--accent-cyan)' : 'var(--text-muted)',
                      cursor: 'pointer',
                    }}
                  >
                    {isFree ? 'Ja (Gratis Strom)' : 'Nein (Gebührenpflichtig)'}
                  </button>
                </div>
              </div>

              {/* Optional Opening Hours & Amenities */}
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
                <div>
                  <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>
                    Öffnungszeiten (optional)
                  </label>
                  <input
                    type="text"
                    placeholder="z.B. 24/7 oder 08:00-20:00"
                    value={openingHoursInput}
                    onChange={(e) => setOpeningHoursInput(e.target.value)}
                    disabled={isSubmitting}
                    style={{
                      width: '100%',
                      padding: '8px 10px',
                      backgroundColor: 'rgba(28, 28, 28, 0.8)',
                      border: '1px solid var(--border-glass)',
                      borderRadius: '6px',
                      color: '#fff',
                      fontSize: '0.85rem',
                    }}
                  />
                </div>

                <div>
                  <label style={{ fontSize: '0.8rem', color: 'var(--text-muted)', display: 'block', marginBottom: '4px' }}>
                    Ausstattung (optional)
                  </label>
                  <div style={{ display: 'flex', gap: '10px', marginTop: '6px' }}>
                    <label style={{ fontSize: '0.75rem', color: '#fff', display: 'flex', alignItems: 'center', gap: '4px', cursor: 'pointer' }}>
                      <input
                        type="checkbox"
                        checked={hasStand}
                        onChange={(e) => setHasStand(e.target.checked)}
                        disabled={isSubmitting}
                      /> Ständer
                    </label>
                    <label style={{ fontSize: '0.75rem', color: '#fff', display: 'flex', alignItems: 'center', gap: '4px', cursor: 'pointer' }}>
                      <input
                        type="checkbox"
                        checked={hasWc}
                        onChange={(e) => setHasWc(e.target.checked)}
                        disabled={isSubmitting}
                      /> WC
                    </label>
                  </div>
                </div>
              </div>
            </div>

            {submitStatus === 'submitting' && (
              <p style={{ color: 'var(--accent-cyan)', marginBottom: '10px', textAlign: 'center', fontWeight: 'bold' }}>
                ⏳ Wird übermittelt ... (wartend)
              </p>
            )}

            {submitStatus === 'rejected' && (
              <div style={{ padding: '8px 12px', backgroundColor: 'rgba(255, 50, 50, 0.15)', border: '1px solid #ff5555', borderRadius: '8px', color: '#ff7777', marginBottom: '10px', fontSize: '0.85rem' }}>
                ✖ Status: <strong>Abgelehnt</strong>. {submitError}
              </div>
            )}

            <button
              onClick={handleSubmit}
              className="btn-gold"
              disabled={!stationName.trim() || isSubmitting}
              style={{ width: '100%', padding: '12px', fontWeight: 'bold', fontSize: '1rem', display: 'flex', justifyContent: 'center', alignItems: 'center', gap: '8px', opacity: isSubmitting ? 0.6 : 1 }}
            >
              <Sparkles size={18} /> {isSubmitting ? 'Wird gespeichert ...' : 'Stationsbeitrag speichern'}
            </button>
          </>
        )}
      </div>
    </div>
  );
};
