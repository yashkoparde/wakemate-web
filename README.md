# WakeMate

> **AI Driver Drowsiness Detection, Hardware Cabin Alerts & Live Pull-Over Navigation**

![Web App](https://img.shields.io/badge/Web_App-HTML%20%7C%20MediaPipe%20%7C%20Web_Serial-0ea5e9?style=flat-square)
![Android](https://img.shields.io/badge/Android-Kotlin%20%7C%20Jetpack_Compose-22c55e?style=flat-square)
![Hardware](https://img.shields.io/badge/Hardware-Arduino_Uno%20%40%209600_baud-f59e0b?style=flat-square)
![License](https://img.shields.io/badge/Built_For-Maruti_Suzuki_SmartPlay-ef4444?style=flat-square)

---

## System Architecture

```mermaid
flowchart LR
    A[External Webcam] --> B[Laptop Web App / Python + MediaPipe]
    B <-->|USB Serial 9600 baud| C[Arduino Uno]
    C -->|D7 / D8| D[Red LED + 5V Buzzer]
    C -->|D2 Reset / D4 OBD| B
    B -->|Alerts & Telemetry| E[Android Companion wake-eyes.apk]
    E --> F[Voice + Siren + 3-Tier Pull-Over Map]
    E --> G[One-Click Call / WhatsApp / SMS SOS]
```

---

## Detection Parameters

| Metric | Threshold / Limit | Trigger Action |
| :--- | :--- | :--- |
| **Eye Aspect Ratio (EAR)** | `< 0.20` for `1.5s` (`5.0s` → immediate `ALARM`) | `WARNING` / `ALARM` |
| **Mouth Aspect Ratio (MAR)** | `> 0.25` for `0.8s` | `WARNING` (Yawn) |
| **Head Pose** | `Yaw > 20°` · `Pitch > 15°` · `Roll > 15°` | `WARNING` (Head Tilt) |
| **Eyes Covered / No Face** | `>= 2.0s` | `CAMERA_OFF` (Red LED ON) |
| **Warning Escalation** | `3` warnings | `ALARM` + Siren + Voice Agent |

---

## Arduino Uno Pinout (`9600` baud)

| Pin | Component | Behavior |
| :--- | :--- | :--- |
| **D2** | Reset Push Button (`INPUT_PULLUP`) | Sends `RESET` → clears `WARNING` / `ALARM` |
| **D4** | OBD Simulation Button (`INPUT_PULLUP`) | Cycles `OBD,scenario,speed,rpm` (`0 / 60 / 100 km/h`) |
| **D7** | Red LED (`220Ω` resistor) | ON during `CAMERA_OFF`, `WARNING`, `ALARM` |
| **D8** | 5V Buzzer | Intermittent (`300ms/500ms`) on `WARNING`; continuous on `ALARM` |

---

## Quick Start

### 1. Web App (Laptop)
```bash
python -m http.server 8080
```
Open **`http://localhost:8080`** in Chrome or Edge, allow Camera & Location permissions, and click **Connect Arduino (USB)**.

### 2. Mate-Eyes AI Sidecar (Optional)
```bash
pip install -U cactus-compute
python mate_eyes_server.py
```

### 3. Android Companion (`wake-eyes.apk`)
Install **[wake-eyes.apk](wake-eyes.apk)** on your Android phone for hardware/laptop link alerts, voice warnings, 3-tier OpenStreetMap pull-over navigation (*Near / Medium / 1–3 km*), and one-click Call/WhatsApp SOS.
