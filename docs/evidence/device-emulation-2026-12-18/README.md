# Emulierte Geräte-Tests — Stand 2026-12-18

Ergebnis: **teilweise erreicht.** Die Bausteine stehen und die FTMS-Protokollschicht ist grün; die beiden
End-to-End-Strecken (Mikrofon, BLE-Funk) sind in diesem Emulator-Image **nicht abgenommen**. Kein Real-Test.

## Offizielle Grundlage (verifiziert)

Bluetooth SIG Assigned Numbers (offizielles SIG-Repo, lokal gesichert unter
/mnt/artix/alma-large/wegweiser/specs/): Fitness Machine 0x1826, Indoor Bike Data 0x2AD2,
Fitness Machine Control Point 0x2AD9, Fitness Machine Feature 0x2ACC, Battery 0x180F / Battery Level 0x2A19.
Modellwahl: Wahoo KICKR CORE als Profil-Label; emuliert wird ausschließlich der SIG-Standard (FTMS),
keine proprietären Wahoo-Kommandos behauptet.

## Was belegt ist

- FTMS-Codec IndoorBikeDataCodec (Little-Endian, Flags, optionale Felder, trunkierte/überschüssige Frames).
  Befehl: ./gradlew :shared:jvmTest --tests de.wegweiser.core.device.IndoorBikeDataCodecTest -> BUILD SUCCESSFUL, 4 Tests.
- TTS-Fixture auf dem Gerät: Google TTS erzeugt 4 deutsche Befehls-WAVs (start/stop/status/unknown),
  Instrumentation TtsFixtureTest OK (1 test). WAVs liegen auf Artix unter .../wegweiser/audio/.
- gRPC-FTMS-Gerät (tools/emulation/kickr_ftms_device.py) registriert sich erfolgreich an der
  Emulator-EmulatedBluetoothService (registerGattDevice -> identity, nimble_bridge startet).
- App- und Test-APK bauen und installieren sauber (assembleDebug + assembleDebugAndroidTest BUILD SUCCESSFUL).

## Was NICHT belegt ist (Blocker, ehrlich)

- BLE-End-to-End: Der Gast-Scanner registriert sich (onScannerRegistered status=0), empfängt aber keine
  Advertising-Pakete des emulierten Geräts; kein GATT-Connect, keine READ/OBSERVE im Geräte-Log.
  BleEmulatedDeviceTest scheitert mit "emulated KICKR not found in scan". Die Netsim-Brücke liefert die
  Advertisements in diesem Image nicht an den Gast-Scan. Nicht abgenommen.
- Mikrofon-End-to-End: Dieser Emulator-Build hat kein funktionsfähiges Host-Audiobackend
  ("Could not init pa", "Unknown audio driver alsa"). gRPC injectAudio blockiert ohne Konsumenten
  (DEADLINE_EXCEEDED) und der Emulator stürzte beim Versuch ab (Crashpad). Der Recognizer lieferte
  error_7 (no match), weil kein Ton ankam. MicCommandTest nicht bestanden. Nicht abgenommen.

## Speicherorte (Nutzerregel)

Große Artefakte auf Artix: AVD, Gradle-Cache, gRPC-Stubs, venv, WAVs, Logs unter /mnt/artix/alma-large/.
Im Repo nur Quellen/Tests/kleine Nachweise. Default-Audioquelle wiederhergestellt, virtuelle PipeWire-Quelle entfernt.

## Nächster sinnvoller Schritt

Real-Test erst mit halbwegs fertiger App und benannter Hardware. Für die Emulator-Strecken: ein Image/Build
mit funktionierendem Audiobackend bzw. ein Gast, dessen BLE-Scan die Netsim-Advertisements empfängt.
