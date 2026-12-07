# P0-11 Menü-Einstiege Negativtests

Datum: 2026-12-06  
Commit: b13de6c  
Tester: Antigravity (Code-Prüfung `BurgerMenu.tsx`; kein manueller Klicktest im Browser/Emulator)  
Umgebung: Statische Code-Prüfung (`src/components/Navigation/BurgerMenu.tsx`, `src/config/features.ts`)

## Burger-Menü-Einträge

| Einstieg | Feature-Key | Erwarteter Status | Tatsächlicher Status | Aktion bei Klick | Ok? |
|---|---|---|---|---|---:|
| Route planen | `routingFree` | demo | `demo` (`featureUiLabel`) | `onOpenPlanRoute?.()` (disabled falls Handler fehlt) | Code ok / UI nicht geprüft |
| Lade-Lounge | `loungeWheel` | beta | `beta` (`featureUiLabel`) | `onOpenLounge()` | Code ok / UI nicht geprüft |
| Scanner | — | — | ohne Feature-Key | `onOpenScanner()` | nicht geprüft |
| GPX | — | — | ohne Feature-Key | `onOpenGpx()` | nicht geprüft |
| Analytics | — | — | ohne Feature-Key | `onOpenAnalytics()` | nicht geprüft |
| Voice | — | — | ohne Feature-Key | `onOpenVoice()` | nicht geprüft |
| BLE | — | — | ohne Feature-Key | `onOpenBle()` | nicht geprüft |
| Demo | — | — | ohne Feature-Key | `onStartDemo()` | nicht geprüft |
| Einstellungen | — | production | nicht als zentrales Cockpit | verteilt | nicht geprüft |
| Rechtliches | — | production | ohne Feature-Key | `onOpenLegal()` | nicht geprüft |

## Beobachtungen

- Tote Buttons (keine Reaktion, kein Feedback): `Route planen` ist jetzt über `disabled={!onOpenPlanRoute || ...}` abgesichert; UI-Klicktest ausstehend.
- Falsche Status-Labels: `Route planen` zeigt `(Demo)`, `Lade-Lounge` zeigt `(Beta)`.
- Überlagerungen / abgeschnittene Labels: nicht geprüft (Browser/Emulator erforderlich).

## Ergebnis

- Bestanden: teilweise (Code-Integration in `BurgerMenu.tsx` ok; manueller Klicktest im Browser/Emulator noch offen)
- Blocker: Manueller Klicktest aller Menü-Einträge auf Ziel-Viewport erforderlich.
