# GPS Track Dashboard — Data Pipeline & Map Web Page

## Overview

The Android Weather App logs GPS coordinates to a **Main Google Sheet** via a Google Apps Script
`doPost` endpoint every ~60 seconds. This document covers:

1. How raw GPS data flows from the app to a per-device Google Sheet
2. How duplicate and redundant data is handled.. data moved to Device Sheet 
3. The structure of the device sheet
4. Step-by-step Apps Script setup instructions
5. How a standalone web page renders the map with stops, dwell time, and travel route

No changes to the Android app are required for any of this.

---

## Architecture

```
Android App
    │  POST JSON every ~60s
    ▼
Main Google Sheet  (raw log — source of truth, doPost writes here)
    │  syncToDeviceSheet() — hourly trigger + manual button
    ▼
Device Google Sheet  (tab: 53934F61)
    │  Row 1: metadata  |  Row 2: headers  |  Row 3+: compressed stops
    ▼
index.html  (Leaflet.js map — reads published CSV, no server needed)
```

---

## Why Compression?

The app logs every ~60 seconds. A full day = ~1,440 raw rows, most of them the same location repeated.

Storing every raw point wastes space and slows the map. Instead, consecutive points within **50 metres**
are merged into a single **stop row**:

```
Raw input (Main Sheet):              Device Sheet output (1 row per stop):
09:00:00  12.9466, 77.7093  ┐
09:01:02  12.9466, 77.7093  ├──►  Arrived:09:00  Departed:10:00  Lat:12.9466  Lon:77.7093  Pts:61
09:02:05  12.9466, 77.7093  ┘
10:01:02  12.9519, 77.7031  ┐
10:02:10  12.9519, 77.7031  ├──►  Arrived:10:01  Departed:10:45  Lat:12.9519  Lon:77.7031  Pts:44
...                          ┘
```

Result: ~1,440 raw rows → ~10–20 compressed stop rows per day.

### Deduplication rule
- Raw data deduplicated on **Timestamp only** — same timestamp = retry duplicate, safe to skip
- **Never** deduplicate on Latitude/Longitude — same coords at different times = valid dwell time data

---

## Part 1: Apps Script Setup (Step-by-Step)

### Step 1 — Open Apps Script on the Main Sheet
1. Open your **Main Google Sheet** (the one receiving GPS logs from the app)
2. Click **Extensions → Apps Script**
3. A new browser tab opens with the script editor
4. You will see the existing `doPost` function — **do not delete it**, the app still needs it to log GPS data
5. Scroll to the very bottom of the existing code

### Step 2 — Get the Device Spreadsheet ID
1. Open the **Device Google Sheet** (the second spreadsheet) in a new tab
2. Look at the URL: `https://docs.google.com/spreadsheets/d/`**`COPY_THIS_PART`**`/edit`
3. Copy that ID — you will paste it in Step 3

### Step 3 — Add the new functions below the existing code
Scroll to the bottom of the existing script (after the closing `}` of `doPost`).
**Add a blank line, then paste the entire block below** — do not touch anything above it:

```javascript
// ─── GPS Stop Sync to Device Sheet ───────────────────────────────────────────

var DEVICE_SHEET_ID = 'PASTE_YOUR_DEVICE_SPREADSHEET_ID_HERE';
var RADIUS_METERS = 15;
var MAX_GAP_SECONDS = 120;

function haversineMeters(lat1, lon1, lat2, lon2) {
  var R = 6371000;
  var dLat = (lat2 - lat1) * Math.PI / 180;
  var dLon = (lon2 - lon1) * Math.PI / 180;
  var a = Math.sin(dLat/2) * Math.sin(dLat/2) +
          Math.cos(lat1 * Math.PI/180) * Math.cos(lat2 * Math.PI/180) *
          Math.sin(dLon/2) * Math.sin(dLon/2);
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function extractToken(deviceId) {
  var s = String(deviceId).trim();
  var match = s.match(/\(ID:\s*([^)]+)\)/i);
  if (match) return match[1].trim().toUpperCase();
  var parts = s.split(/[\s():\[\]]+/);
  for (var i = parts.length - 1; i >= 0; i--) {
    if (/^[A-Fa-f0-9]{8}$/.test(parts[i])) return parts[i].toUpperCase();
  }
  return null;
}

function getOrCreateTab(deviceSS, token) {
  var sheet = deviceSS.getSheetByName(token);
  if (sheet) return sheet;

  if (token === 'Others') {
    sheet = deviceSS.insertSheet('Others');
    sheet.appendRow(['Arrived','Departed','Latitude','Longitude','Accuracy_avg','Point_Count','Device_ID']);
    return sheet;
  }

  // New device — auto-create its tab with metadata + headers
  sheet = deviceSS.insertSheet(token);
  sheet.appendRow(['Device: ' + token + ' | Created: ' + new Date().toDateString()]);
  sheet.appendRow(['Arrived','Departed','Latitude','Longitude','Accuracy_avg','Point_Count']);
  return sheet;
}

function getLastDataRow(tab) {
  var vals = tab.getDataRange().getValues();
  for (var r = vals.length - 1; r >= 0; r--) {
    var d = new Date(vals[r][1]);
    if (!isNaN(d.getTime())) {
      return { rowIndex: r + 1, data: vals[r] };
    }
  }
  return null;
}

function syncToDeviceSheet() {
  var mainSheet = SpreadsheetApp.getActiveSpreadsheet().getSheets()[0];
  var rows = mainSheet.getDataRange().getValues();
  if (rows.length <= 1) return;

  var deviceSS = SpreadsheetApp.openById(DEVICE_SHEET_ID);

  // Group all raw rows by device token; store rowIndex for later deletion
  var byToken = {};
  for (var j = 2; j < rows.length; j++) {
    var ts = new Date(rows[j][0]);
    if (isNaN(ts.getTime())) continue;
    var token = extractToken(rows[j][3]);
    var key = token || 'Others';
    if (!byToken[key]) byToken[key] = [];
    byToken[key].push({
      ts:       ts,
      lat:      rows[j][1],
      lon:      rows[j][2],
      acc:      rows[j][4],
      deviceId: rows[j][3],
      rowIndex: j + 1
    });
  }

  var totalStops = 0;

  for (var t in byToken) {
    var tab = getOrCreateTab(deviceSS, t);
    var isOthers = (tab.getName() === 'Others');

    // Find last written data row
    var lastWritten = getLastDataRow(tab);
    var reprocessFrom = null;
    if (lastWritten) {
      var lastArrived = new Date(lastWritten.data[0]);
      var todayStr = new Date().toDateString();
      if (lastArrived.toDateString() === todayStr) {
        // Today's open stop — delete and reprocess so it gets extended with new points
        reprocessFrom = lastArrived;
        tab.deleteRow(lastWritten.rowIndex);
        Logger.log('Reprocessing open stop for ' + t + ' from: ' + reprocessFrom);
      } else {
        // Previous day's closed stop — don't delete it, just pick up from after its Departed
        reprocessFrom = new Date(lastWritten.data[1]);
        Logger.log('Resuming ' + t + ' after closed stop: ' + reprocessFrom);
      }
    }

    // Sort ascending by timestamp — keep allRaws for deletion tracking
    var allRaws = byToken[t].sort(function(a, b) { return a.ts - b.ts; });
    var raws = reprocessFrom
      ? allRaws.filter(function(p) { return p.ts > reprocessFrom; })
      : allRaws;
    if (!raws.length) { Logger.log('No new rows for: ' + t); continue; }

    // Cluster: 15m radius AND 120s gap AND same calendar day
    var stops = [];
    var cluster = {
      arrived:  raws[0].ts,
      departed: raws[0].ts,
      lat:      raws[0].lat,
      lon:      raws[0].lon,
      accSum:   raws[0].acc,
      count:    1,
      deviceId: raws[0].deviceId
    };

    for (var k = 1; k < raws.length; k++) {
      var p = raws[k];
      var gapSeconds = (p.ts - cluster.departed) / 1000;
      var withinRadius = haversineMeters(cluster.lat, cluster.lon, p.lat, p.lon) <= RADIUS_METERS;
      var withinGap = gapSeconds < MAX_GAP_SECONDS;
      var sameDay = p.ts.toDateString() === cluster.departed.toDateString();
      if (withinRadius && withinGap && sameDay) {
        cluster.departed = p.ts;
        cluster.accSum += p.acc;
        cluster.count++;
      } else {
        stops.push(cluster);
        cluster = {
          arrived:  p.ts,
          departed: p.ts,
          lat:      p.lat,
          lon:      p.lon,
          accSum:   p.acc,
          count:    1,
          deviceId: p.deviceId
        };
      }
    }
    stops.push(cluster); // final open stop

    // Write to device sheet — only queue rows for deletion if write succeeds
    try {
      for (var s = 0; s < stops.length; s++) {
        var st = stops[s];
        var rowData = [
          st.arrived,
          st.departed,
          st.lat,
          st.lon,
          Math.round((st.accSum / st.count) * 10) / 10,
          st.count
        ];
        if (isOthers) rowData.push(st.deviceId);
        tab.appendRow(rowData);
        totalStops++;
      }

      Logger.log('Tab ' + t + ': wrote ' + stops.length + ' stops');

    } catch (e) {
      Logger.log('ERROR writing tab ' + t + ': ' + e.message);
    }
  }

  Logger.log('Total stops written: ' + totalStops);
  // Deletion is handled separately by cleanupPreviousDayRaw() at 1 AM daily
}

// ─── Daily cleanup: deletes previous day's raw rows whose device has a known tab ─

function cleanupPreviousDayRaw() {
  var mainSheet = SpreadsheetApp.getActiveSpreadsheet().getSheets()[0];
  var deviceSS = SpreadsheetApp.openById(DEVICE_SHEET_ID);

  // Collect known device token names from device sheet tabs (8-char hex only)
  var knownTokens = {};
  deviceSS.getSheets().forEach(function(s) {
    if (/^[A-Fa-f0-9]{8}$/i.test(s.getName())) {
      knownTokens[s.getName().toUpperCase()] = true;
    }
  });

  // Yesterday: full day midnight-to-midnight
  var now = new Date();
  var todayMidnight = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  var yesterdayMidnight = new Date(todayMidnight.getTime() - 86400000);

  var rows = mainSheet.getDataRange().getValues();
  var toDelete = [];

  for (var i = 2; i < rows.length; i++) {   // skip 2 header rows
    var ts = new Date(rows[i][0]);
    if (isNaN(ts.getTime())) continue;
    if (ts < yesterdayMidnight || ts >= todayMidnight) continue;  // only yesterday
    var token = extractToken(rows[i][3]);
    if (!token || !knownTokens[token]) continue;  // only rows with a known device tab
    toDelete.push(i + 1);  // 1-based sheet row
  }

  if (!toDelete.length) {
    Logger.log('Cleanup: nothing to delete for ' + yesterdayMidnight.toDateString());
    return;
  }

  toDelete.sort(function(a, b) { return b - a; });  // bottom-to-top
  var deleted = 0, skipped = 0;
  toDelete.forEach(function(r) {
    try {
      if (r > 2 && r <= mainSheet.getLastRow()) {
        mainSheet.deleteRow(r);
        deleted++;
      } else { skipped++; }
    } catch (e) {
      skipped++;
      Logger.log('Skip row ' + r + ': ' + e.message);
    }
  });
  Logger.log('Cleanup done — date: ' + yesterdayMidnight.toDateString() +
             ' | deleted=' + deleted + ' skipped=' + skipped);
}

function createDailyCleanupTrigger() {
  var triggers = ScriptApp.getProjectTriggers();
  for (var i = 0; i < triggers.length; i++) {
    if (triggers[i].getHandlerFunction() === 'cleanupPreviousDayRaw') {
      ScriptApp.deleteTrigger(triggers[i]);
    }
  }
  ScriptApp.newTrigger('cleanupPreviousDayRaw')
    .timeBased().everyDays(1).atHour(1).create();
  Logger.log('Daily 1 AM cleanup trigger created');
}

function createHourlyTrigger() {
  var triggers = ScriptApp.getProjectTriggers();
  for (var i = 0; i < triggers.length; i++) {
    if (triggers[i].getHandlerFunction() === 'syncToDeviceSheet') {
      ScriptApp.deleteTrigger(triggers[i]);
    }
  }
  ScriptApp.newTrigger('syncToDeviceSheet')
    .timeBased().everyHours(1).create();
  Logger.log('Hourly trigger created');
}
```

### Step 4 — Replace the Device Spreadsheet ID
In the pasted code, find this line:
```
var DEVICE_SHEET_ID = 'PASTE_YOUR_DEVICE_SPREADSHEET_ID_HERE';
```
Replace `PASTE_YOUR_DEVICE_SPREADSHEET_ID_HERE` with the ID you copied in Step 2.

### Step 5 — Save
Press **Ctrl+S**. If prompted for a project name, enter `WeatherGPSSync`.

### Step 6 — Run first sync manually
1. In the function dropdown (top toolbar), select **`syncToDeviceSheet`**
2. Click **▶ Run**
3. First time only: a permissions dialog appears → click **Review permissions** → choose your Google account → click **Allow**
4. Click **▶ Run** again after allowing permissions
5. Click **View → Execution log** — should show: `Stops written: X`

### Step 7 — Verify device sheet
Open the Device Google Sheet → tab `53934F61` should now show:
- **Row 1:** `Device: Samsung SM-G781B | ID: 53934F61 | Owner: | Created: 2026-09-08`
- **Row 2:** `Arrived | Departed | Latitude | Longitude | Accuracy_avg | Point_Count`
- **Row 3+:** compressed stop rows (far fewer than 329 — nearby repeated points merged)

### Step 8 — Set up hourly auto-sync
1. In the function dropdown, select **`createHourlyTrigger`**
2. Click **▶ Run**
3. Verify: left sidebar → clock icon (**Triggers**) → entry for `syncToDeviceSheet` showing "Every hour"

### Step 9 — Set up daily 1 AM cleanup
1. In the function dropdown, select **`createDailyCleanupTrigger`**
2. Click **▶ Run**
3. Verify: Triggers list → second entry for `cleanupPreviousDayRaw` showing "Every day", 1 AM

**What the cleanup does:**
- Runs at 1:00 AM every night
- Deletes only **yesterday's** raw rows from the Main Sheet
- Only deletes rows whose device token **has a matching tab** in the Device Sheet (known devices)
- Rows for unknown devices are left untouched

---

## Part 2: Device Sheet Structure

### Known device tab (e.g. `53934F61`)
The script extracts the token from `Device_ID` column (e.g. `Samsung SM-G781B (ID: 53934F61)` → `53934F61`)
and looks for a tab with that name. Since you already created it manually, the script routes directly to it.

**Row 1 — already set up by you (not touched by script)**
**Row 2 — Column headers (already set up by you):**

| A: Arrived | B: Departed | C: Latitude | D: Longitude | E: Accuracy_avg | F: Point_Count |
|---|---|---|---|---|---|

**Row 3+ — One compressed stop row per location visited**

### "Others" tab (auto-created for unknown devices)
If a row in the main sheet has a `Device_ID` whose token does not match any existing tab,
the script creates an **"Others"** tab automatically and routes it there.
The "Others" tab has an extra column G: `Device_Token` so you can tell entries apart.

### Column definitions

| Column | Description |
|---|---|
| Arrived | Timestamp of first raw point at this location |
| Departed | Timestamp of last raw point before moving away |
| Latitude | Latitude of the stop (from first point of the cluster) |
| Longitude | Longitude of the stop (from first point of the cluster) |
| Accuracy_avg | Rolling average GPS accuracy in metres (10–20m = good GPS, 100m = WiFi/cell fallback) |
| Point_Count | Number of raw points merged (~60 per hour). High = long reliable stay; 1 = just passing through |

**Dwell time** = `Departed − Arrived` — already computed in the sheet, no extra math needed on the web page.

### Publish the sheet for web page access
1. In the device spreadsheet: **File → Share → Publish to web**
2. Select sheet **`53934F61`** → format **CSV** → click **Publish**
3. Copy the URL — this is what `index.html` uses to fetch data
4. The web page skips Row 1 (metadata) and Row 2 (headers), reads data from Row 3 onwards
5. No API key required — the published CSV URL is public read-only

---

## Part 3: Map Web Page (`index.html`)

### Stack
| Library | Purpose | API key? |
|---|---|---|
| Leaflet.js | Interactive map with pins, route lines, animation | No |
| PapaParse | Parse published CSV from Google Sheets | No |
| Nominatim (OSM) | Reverse geocoding — lat/lon → street address | No |

Single HTML file, no build step, no backend server required.

### Layout

**Desktop (> 768px)**
```
┌─────────────┬──────────────────────────────┬────────────────┐
│  Date Panel │         MAP (Leaflet)        │ Journey Panel  │
│  (left)     │                              │ (right, slide) │
│  Device name│  Pins · Route · Animation    │ Stop cards     │
│  7-day nav  │                              │ Summary strip  │
│  ↺ Sync     │                              │ Legend         │
│  ▶ Play     │                              │                │
│  ⊙ + −      │                              │                │
└─────────────┴──────────────────────────────┴────────────────┘
```

**Mobile (≤ 768px)**
```
┌─────────────────────────────────────────┐
│  [Device name]   [↺] [⊙] [▶]  (top bar)│
│  [‹] [T][F][S][S][M][T][W] [›]          │
├─────────────────────────────────────────┤
│                                         │
│         MAP (full screen)               │
│                                         │
├─────────────────────────────────────────┤
│  ▲  Journey Sheet (swipe up)            │
│     Stop cards · Summary · Legend       │
└─────────────────────────────────────────┘
```

### Features

| Feature | Detail |
|---|---|
| Device name | Read from Row 1 of the CSV, shown in header |
| Rolling 7-day date picker | Always ends on today; ‹ › to go back in time |
| URL sharing | `?date=YYYY-MM-DD` param — shareable link per day |
| Stop pins | Color-coded by dwell time (see legend), size by duration |
| Pin popup | Stop N: Address, arrived–departed, dwell, pts, Open in Maps |
| Duplicate location handling | Overlapping pins offset ~8m so each is individually clickable |
| Reverse geocoding | Nominatim (rate-limited 350ms/stop), cached per session |
| Travel route | Color-gradient polyline with direction arrows |
| Play Route animation | Glowing dot travels stop-to-stop, trail draws progressively, popup labels each stop |
| Sync Data | Re-fetches CSV with cache-bust timestamp |
| Fit button ⊙ | Fits map to all stops for selected day |
| Zoom + / − | Zoom controls in panel (desktop) / top bar (mobile) |
| Dark glass UI | `rgba(8,17,31,0.72)` + `backdrop-filter: blur(28px)` panels |
| Dark popups | Leaflet popups styled to match the dark theme |

### Pin colour legend

| Colour | Dwell time |
|---|---|
| 🟢 Green | Start of day |
| 🔵 Sky blue | < 5 min |
| 🟠 Orange | 5 – 30 min |
| 🟡 Amber | 30 min – 1 hr |
| 🔴 Red | 1 – 2 hr |
| 🟣 Purple | 2 – 4 hr |
| 🟤 Deep violet | 4 – 8 hr |
| 🔴 Crimson | End of day / 8 hr+ |

### Planned improvements
- **Cloudflare Worker** — proxy the Google Sheets URL so it is never exposed in the browser
- **Cloudflare Pages** — host `index.html` with global CDN, auto-deploy on git push
- **PWA** — `manifest.json` + service worker so the page installs as a home-screen app on Android/iOS

---

## Verification Checklist

| Check | Expected result |
|---|---|
| First manual sync | Stop rows appear in device sheet row 3+ |
| Point_Count for 1-hour stay | ~60 |
| Dwell time | `Departed − Arrived` matches real time spent |
| Hourly trigger | Apps Script → Executions shows one run per hour |
| Daily cleanup trigger | Apps Script → Executions shows one run per day at 1 AM |
| Web page loads | Device name shown in header, pins render on map |
| Date picker | Selecting a day filters pins and stop cards correctly |
| Sync button | Spinner appears, new stops load without page refresh |
| Pin popup | Shows correct stop label, address, times, dwell, Maps link |
| Play Route | Dot travels each stop, trail draws, popup labels each stop |

---

## Notes

- **`doPost` stays unchanged** — the app continues logging raw GPS to the Main Sheet as before
- **Main sheet is never deleted** — it remains the raw source of truth / audit log
- **Accuracy 100m rows** are from Doze-mode GPS fallback (`PRIORITY_BALANCED_POWER_ACCURACY`) — still valid data
- **15m radius clustering** is tighter than original 50m — better for distinguishing nearby stops in dense areas
- **Point_Count = 1** on the map = device was just passing through, not staying
- The device sheet tab name (`53934F61`) is the device identifier — no Device_ID column needed
- **Google Sheets CSV URL** is currently hardcoded in `index.html` — migration to Cloudflare Worker secret is planned
