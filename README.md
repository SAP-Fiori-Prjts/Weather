channel '4bf80eb com.t.weatherapp/com.t.weatherapp.MainActivity' ~ Channel is unrecoverably broken and will be disposed!
2026-09-03 23:56:38.237  2489-2716  Finsky                  pid-2489                             E  [53] ItemStore: getItems RPC failed for item com.t.weatherapp
2026-09-03 23:56:38.342  2489-2716  Finsky                  pid-2489                             E  [53] ItemStore: getItems RPC failed for item com.t.weatherapp

# Weather App — Android Location Tracker

A native Android weather app built with **Kotlin + Jetpack Compose** that displays real-time weather data for your current location and silently logs GPS coordinates to Google Sheets every 15 minutes in the background.

---

## Features

### Weather Display
- **Current conditions** — temperature, weather condition, wind speed + compass direction, humidity, feels like, UV index, rain probability, air quality (AQI)
- **Temperature unit toggle** — tap °C / °F chip to switch; preference is saved and restored across app restarts
- **Hourly forecast** — next 24 hours with weather icon and temperature; current hour highlighted as "Now"; updates correctly with selected unit
- **10-day forecast** — daily min/max temperatures with proportional gradient bar and weather icons; adapts to °C or °F
- **Sunrise & sunset times** for the current day
- **Dynamic background** — gradient shifts between clear-blue (day), deep-navy (night), and slate-grey (cloudy/rain)
- **Pull-to-refresh** — swipe down to force a fresh weather fetch
- **Last updated** timestamp shown below the condition label
- **Share weather** — tap ↑ Share to send current conditions as text via any app (WhatsApp, email, SMS, etc.)

### Banners & Smart Warnings
- **No internet banner** — red banner shown if the device has no network; cached weather data stays visible
- **Stale data warning** — amber banner shown if data is more than 1 hour old with exact age ("Data is 2h old")
- **Auto-refresh on resume** — if data is older than 30 minutes when the app comes back to foreground, a refresh triggers automatically
- **GPS age check** — last known location older than 5 minutes is discarded; app requests a fresh GPS fix

### Location Permission
- **First launch** — permission dialog is shown automatically
- **Permission denied** — retry prompt shown on screen
- **Permission permanently blocked** — screen shows "Open Settings" button that deep-links directly to the app's permission settings page
- **Permission restored** — if user goes to Settings and grants it, the app detects this on resume and loads weather immediately

### Background GPS Logging
- Logs GPS coordinates silently to **Google Sheets** every **15 minutes** via Google Apps Script
- Logging continues when the app is closed or the screen is off
- Automatically restarts after a **phone reboot** (BootReceiver)
- Re-registers WorkManager on every app launch — **survives cache clear**
- Each log entry includes: `latitude`, `longitude`, `accuracy (metres)`, `timestamp`, `device ID`

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose + Material3 |
| Architecture | Single-Activity, state hoisting |
| Background tasks | WorkManager (PeriodicWorkRequest, 15 min) |
| Location | FusedLocationProviderClient (Google Play Services) |
| Weather API | [Open-Meteo](https://open-meteo.com/) — free, no API key |
| Networking | Retrofit 2 + Gson + OkHttp3 |
| GPS logging backend | Google Apps Script → Google Sheets |
| Reverse geocoding | Android Geocoder |
| Min SDK | 27 (Android 8.1) |
| Target SDK | 37 (Android 15) |
| Build | AGP 9.3.1, Kotlin 2.2.10, Compose BOM 2026.02.01 |

---

## Project Structure

```
app/src/main/
├── java/com/t/weatherapp/
│   ├── MainActivity.kt           # Entry point, state management, weather fetch
│   ├── WeatherScreen.kt          # Full Compose UI
│   ├── WeatherApiService.kt      # Retrofit interface + data models
│   ├── LocationLoggingWorker.kt  # WorkManager worker — background GPS → Sheets
│   └── BootReceiver.kt           # BroadcastReceiver — restarts logging after reboot
└── AndroidManifest.xml
```

---

## Weather API

Uses [Open-Meteo](https://open-meteo.com/) — completely free, no account or API key needed.

**Endpoint used:**
```
GET https://api.open-meteo.com/v1/forecast
  ?current_weather=true
  &hourly=temperature_2m,relative_humidity_2m,apparent_temperature,
          precipitation_probability,uv_index,weathercode
  &daily=weather_code,sunrise,sunset,temperature_2m_max,temperature_2m_min
  &timezone=auto
  &forecast_days=10
  &latitude={lat}&longitude={lon}

GET https://air-quality-api.open-meteo.com/v1/air-quality
  ?hourly=european_aqi
  &timezone=auto
  &latitude={lat}&longitude={lon}
```

Weather and AQI are fetched **in parallel** using Kotlin `async`/`await` — the app does not wait for AQI to finish before displaying weather.

---

## Google Sheets Logging Setup

The app posts JSON to a **Google Apps Script** web app URL which appends a row to a Google Sheet.

**Payload sent (JSON POST):**
```json
{
  "latitude": 12.9716,
  "longitude": 77.5946,
  "accuracy_meters": 12.5,
  "timestamp": "2026-09-03 14:30:00",
  "device_id": "Samsung Galaxy S21 (ID: A3F2BC91)"
}
```

**Google Sheets — required column headers (Row 1):**

| A | B | C | D | E |
|---|---|---|---|---|
| Timestamp | Latitude | Longitude | Accuracy (m) | Device ID |

**Google Apps Script — full working code (supports accuracy_meters):**
```javascript
function doPost(e) {
  try {
    var sheet = SpreadsheetApp.getActiveSpreadsheet().getActiveSheet();
    var data = JSON.parse(e.postData.contents);
    sheet.appendRow([
      data.timestamp,
      data.latitude,
      data.longitude,
      data.accuracy_meters,
      data.device_id
    ]);
    return ContentService
      .createTextOutput(JSON.stringify({ status: "ok" }))
      .setMimeType(ContentService.MimeType.JSON);
  } catch (err) {
    return ContentService
      .createTextOutput(JSON.stringify({ status: "error", message: err.toString() }))
      .setMimeType(ContentService.MimeType.JSON);
  }
}
```

**How to fix accuracy_meters not appearing in your sheet:**
1. Open your Google Apps Script project (Extensions → Apps Script)
2. Replace the existing `doPost` function with the code above
3. Click **Deploy → Manage deployments**
4. Click the pencil (edit) icon on the existing deployment
5. Change **Version** to **"New version"**
6. Click **Deploy** — the URL stays the same, no change needed in the app
7. In the Google Sheet, make sure Row 1 has headers: `Timestamp | Latitude | Longitude | Accuracy (m) | Device ID`

**Script URL** is hardcoded in `LocationLoggingWorker.kt`:
```
https://script.google.com/macros/s/AKfycbwRg35ecxkZIu9auwejtXjBzLXwLV156ADlEF3XtyfIj5TyAVNtmAglPfwWdLbBHhL-/exec
```

---

## Permissions

| Permission | Why |
|---|---|
| `ACCESS_FINE_LOCATION` | GPS coordinates for weather + logging |
| `ACCESS_COARSE_LOCATION` | Fallback if fine location unavailable |
| `ACCESS_BACKGROUND_LOCATION` | Log GPS when app is not on screen (Android 10+) |
| `RECEIVE_BOOT_COMPLETED` | Re-register WorkManager after phone restart |
| `INTERNET` | Weather API + Google Sheets upload |
| `FOREGROUND_SERVICE` | Required for WorkManager on newer Android |
| `FOREGROUND_SERVICE_LOCATION` | Required for location in foreground service |
| `WAKE_LOCK` | Keep WorkManager alive during background execution |

> **Note:** On Android 10+, `ACCESS_BACKGROUND_LOCATION` must be granted separately. The app will prompt the user after granting the standard location permission.

---

## Background Logging Behaviour

| Scenario | Behaviour |
|---|---|
| App open | Logs every 15 min ✅ |
| App closed (screen off) | Logs every 15 min ✅ |
| Cache cleared | Re-registers on next app open ✅ |
| Phone restarted | BootReceiver re-registers WorkManager automatically ✅ |
| Fresh install, never opened | Cannot log — Android OS restriction. Must open app once to register WorkManager. |

---

## Emulator Setup (Important)

The app **will show a black screen** on the default emulator GPU setting. Fix:

1. Open **AVD Manager** in Android Studio
2. Edit the virtual device → **Show Advanced Settings**
3. Set **Graphics** to `Software - SWIFTSHADER`
4. **Cold Boot** the emulator

This is an emulator-only issue. Physical devices are not affected.

---

## Build & Run

```bash
# Clone
git clone https://github.com/SAP-Fiori-Prjts/Weather.git
cd Weather

# Open in Android Studio and sync Gradle
# Run on emulator (use Software - SWIFTSHADER) or physical device

# Or build APK from terminal
./gradlew assembleDebug
```

**Requirements:**
- Android Studio Meerkat or newer
- JDK 11+
- Android emulator API 27+ or physical device Android 8.1+

---

## Known Limitations

- **By design:** The app cannot log GPS in the background before the user opens it for the first time. This is an Android OS security restriction — WorkManager cannot be registered without at least one app launch.
- On very aggressive battery-saving ROMs (Xiaomi MIUI, OnePlus OxygenOS), the OS may kill WorkManager tasks. Users need to whitelist the app in battery settings.
- Background location permission (`ACCESS_BACKGROUND_LOCATION`) on Android 10+ must be granted via Settings → App → Permissions — Android no longer allows apps to show a dialog for it directly.
