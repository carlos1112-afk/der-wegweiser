# Emulierte Geräte-Tests

Stand 2026-12-18. Diese Strecke ist eine Emulator-Vorabnahme, kein Test physischer Hardware.

## Zielbild

- **Sprache:** Google TTS im Android-Emulator erzeugt deutsche Befehle als WAV. PipeWire führt sie über eine dedizierte virtuelle Quelle in den Emulator-Mikrofoneingang. Der Test liest das echte `SpeechRecognizer`-Ergebnis und führt es durch `SpeechCommandParser`.
- **BLE:** Ein Wahoo-KICKR-CORE-ähnliches Testgerät wird über die vom Android-Emulator bereitgestellte `EmulatedBluetoothService`-gRPC-Schnittstelle registriert. Es verwendet die standardisierten Bluetooth-SIG-Dienste FTMS (`0x1826`), Indoor Bike Data (`0x2AD2`), Fitness Machine Control Point (`0x2AD9`) und Battery Service (`0x180F` / `0x2A19`). Herstellerinterna werden nur verwendet, wenn eine offizielle Wahoo-Quelle sie belegt.
- **Speicherorte:** WAV, virtuelle AVD, gRPC-Stubs, Gradle-Cache, Screenshots und Rohlogs liegen unter `/mnt/artix/alma-large/wegweiser`. Kleine README-/JUnit-Ergebnisse können unter `docs/evidence/` bleiben.

## Bewusste Grenzen

TTS-Erkennung über einen virtuellen Eingang beweist weder Mikrofonhardware noch Spracherkennung am Lenker. Ein gRPC-GATT-Gerät beweist weder Funkstrecke, Pairing-Verhalten eines konkreten Trainers noch dessen vollständige Firmware. Der reale Test folgt erst mit einer ausreichend integrierten App und benannter Hardware.

## Abnahmeformat

Jeder Lauf speichert Befehl, Exit-Code, installierten APK-Hash und die erkannten Texte bzw. BLE-Rohframes. Fehler und Timeouts werden nicht als erkannte Befehle oder Messwerte gezählt.
