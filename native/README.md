# Wegweiser Native (Welle 1 Gerüst)

**Bibel der Schande gilt.** Evidence vor Behauptung. Legacy Capacitor-Tree unter Repo-Root bleibt Referenz, nicht Bauziel.

## Module

| Modul | Pfad | Rolle |
|---|---|---|
| `shared` | KMP `commonMain` + android + jvm | Verträge, Validierung, Ledger-Ports |
| `androidApp` | Jetpack Compose | Native Shell (kein WebView) |
| `server` | Ktor/Netty | Health + portable Adapter-Skizze |
| `docker-compose.yml` | PostGIS 16 | Lokale DB |

## Toolchain (belegt auf diesem Host)

- JDK: Temurin 21 unter `~/.local/jdk/temurin-21` (System-JDK 27 ist zu neu für AGP)
- Android SDK: `~/Android/Sdk`
- Docker: für PostGIS

```bash
export JAVA_HOME="$HOME/.local/jdk/temurin-21"
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
cd native
```

## Befehle

```bash
# Unit-Tests (KMP common + server)
./gradlew :shared:cleanAllTests :shared:allTests :server:test

# Android Debug-APK
./gradlew :androidApp:assembleDebug

# Server lokal (ohne DB = health not_configured, status ok)
./gradlew :server:run

# Optional PostGIS
docker compose up -d
export DATABASE_URL="jdbc:postgresql://127.0.0.1:5432/wegweiser"
export DATABASE_USER=wegweiser
export DATABASE_PASSWORD=wegweiser_dev_only
./gradlew :server:run
curl -s http://127.0.0.1:8080/health
```

## Rückrollweg

- Gesamtes Native-Gerüst: Verzeichnis `native/` entfernen / Git revert
- Compose-Stack: `docker compose down -v`

## Was bewusst noch fehlt (nicht „fertig“)

- Echte Karte/GPS-Permission-Flow
- Valhalla/BRouter-Adapter
- Firebase-Adapter-Implementierung
- iOS/SwiftUI
- Secrets/Provider-Keys
