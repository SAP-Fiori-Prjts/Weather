# GPS Track Dashboard — Data Pipeline & Map Web Page

8/16/2026 23:04:05	9/5/2026 13:35:00	12.9466605	77.7092547	33.3	7
9/5/2026 14:38:47	9/5/2026 14:38:47	12.9519188	77.7030857	10.8	1
9/5/2026 15:06:26	9/6/2026 18:19:48	12.946611	77.7093038	82.8	289
9/6/2026 18:20:52	9/6/2026 18:29:56	12.9559013	77.7050051	21.9	10
9/6/2026 18:30:58	9/6/2026 18:40:04	12.9470853	77.7089602	14.3	10
9/6/2026 18:41:06	9/7/2026 10:41:01	12.9466714	77.709251	84.5	940
9/7/2026 14:38:17	9/7/2026 14:41:19	12.9774401	77.7164136	200	4
9/7/2026 14:42:19	9/7/2026 16:19:15	12.9790335	77.7141638	99.5	97
9/7/2026 16:50:43	9/8/2026 10:17:34	12.9466415	77.7092725	82.8	1035
9/8/2026 18:39:18	9/8/2026 18:50:56	12.9619384	77.7164194	11.8	12
9/8/2026 18:51:26	9/8/2026 18:52:27	12.9501108	77.7070488	19.5	2
9/8/2026 18:55:27	9/8/2026 19:24:39	12.9467738	77.7091834	46.3	28
## Overview..

The Android Weather App logs GPS coordinates to a **Main Google Sheet** via a Google Apps Script
`doPost` endpoint every ~60 seconds. This document covers:

1. How raw GPS data flows from the app to a per-device Google Sheet
2. How duplicate and redundant data is handled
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
var RADIUS_METERS = 50;

function haversineMeters(lat1, lon1, lat2, lon2) {
  var R = 6371000;
  var dLat = (lat2 - lat1) * Math.PI / 180;
  var dLon = (lon2 - lon1) * Math.PI / 180;
  var a = Math.sin(dLat/2) * Math.sin(dLat/2) +
          Math.cos(lat1 * Math.PI/180) * Math.cos(lat2 * Math.PI/180) *
          Math.sin(dLon/2) * Math.sin(dLon/2);
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

// Extracts the token from "Samsung SM-G781B (ID: 53934F61)" → "53934F61"
// Case-insensitive, handles extra spaces, falls back to scanning for 8-char hex token
function extractToken(deviceId) {
  var s = String(deviceId).trim();
  var match = s.match(/\(ID:\s*([^)]+)\)/i);
  if (match) return match[1].trim().toUpperCase();
  // Fallback: look for any 8-character hex segment
  var parts = s.split(/[\s():\[\]]+/);
  for (var i = parts.length - 1; i >= 0; i--) {
    if (/^[A-Fa-f0-9]{8}$/.test(parts[i])) return parts[i].toUpperCase();
  }
  return null;
}

// Returns the matching tab by token, or the "Others" tab (created if needed)
function getOrCreateTab(deviceSS, token) {
  var sheet = deviceSS.getSheetByName(token);
  if (sheet) return sheet;

  // No matching tab — route to "Others"
  var others = deviceSS.getSheetByName('Others');
  if (!others) {
    others = deviceSS.insertSheet('Others');
    others.appendRow(['Arrived','Departed','Latitude','Longitude','Accuracy_avg','Point_Count','Device_ID']);
  }
  return others;
}

function syncToDeviceSheet() {
  var mainSheet = SpreadsheetApp.getActiveSpreadsheet().getSheets()[0];
  var rows = mainSheet.getDataRange().getValues();
  if (rows.length <= 1) return;

  var deviceSS = SpreadsheetApp.openById(DEVICE_SHEET_ID);

  // Group raw rows by token
  var byToken = {};
  for (var j = 1; j < rows.length; j++) {
    var token = extractToken(rows[j][3]); // column D = Device_ID
    var key = token || 'Others';
    if (!byToken[key]) byToken[key] = [];
    byToken[key].push({ ts: new Date(rows[j][0]), lat: rows[j][1], lon: rows[j][2], acc: rows[j][4], token: key, deviceId: rows[j][3] });
  }

  var totalStops = 0;

  for (var t in byToken) {
    var tab = getOrCreateTab(deviceSS, t);
    var isOthers = (tab.getName() === 'Others');
    var existingRows = tab.getDataRange().getValues();

    // Scan backwards to find last row with a valid date in column B (Departed)
    // This skips metadata row 1 and header row 2 safely
    var lastDataRow = null;
    var lastDataRowIndex = null;
    for (var r = existingRows.length - 1; r >= 0; r--) {
      var d = new Date(existingRows[r][1]);
      if (!isNaN(d.getTime())) {
        lastDataRow = existingRows[r];
        lastDataRowIndex = r + 1; // 1-based row number
        break;
      }
    }

    var lastDeparted = lastDataRow ? new Date(lastDataRow[1]) : null;

    // Filter to new rows only, sort ascending
    var newRaws = byToken[t].filter(function(p) {
      return !lastDeparted || p.ts > lastDeparted;
    });
    if (!newRaws.length) { Logger.log('No new rows for tab: ' + t); continue; }
    newRaws.sort(function(a, b) { return a.ts - b.ts; });

    // Last open stop — may still be extendable with new points
    var openStop = lastDataRow ? {
      arrived: lastDataRow[0], departed: lastDataRow[1],
      lat: lastDataRow[2], lon: lastDataRow[3],
      accSum: lastDataRow[4], count: lastDataRow[5],
      rowIndex: lastDataRowIndex
    } : null;

    var newStops = [];
    for (var k = 0; k < newRaws.length; k++) {
      var p = newRaws[k];
      if (openStop && haversineMeters(openStop.lat, openStop.lon, p.lat, p.lon) <= RADIUS_METERS) {
        openStop.departed = p.ts;
        openStop.accSum = ((openStop.accSum * openStop.count) + p.acc) / (openStop.count + 1);
        openStop.count++;
      } else {
        if (openStop) newStops.push(openStop);
        openStop = { arrived: p.ts, departed: p.ts, lat: p.lat, lon: p.lon,
                     accSum: p.acc, count: 1, rowIndex: null, token: p.token, deviceId: p.deviceId };
      }
    }
    if (openStop) newStops.push(openStop);

    for (var s = 0; s < newStops.length; s++) {
      var st = newStops[s];
      var rowData = [st.arrived, st.departed, st.lat, st.lon,
                     Math.round(st.accSum * 10) / 10, st.count];
      if (isOthers) rowData.push(st.deviceId); // full Device_ID from main sheet
      if (s === 0 && st.rowIndex) {
        tab.getRange(st.rowIndex, 1, 1, rowData.length).setValues([rowData]);
      } else {
        tab.appendRow(rowData);
      }
      totalStops++;
    }
  }

  Logger.log('Total stops written: ' + totalStops);
}

function createHourlyTrigger() {
  // Delete existing triggers first to avoid duplicates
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

### Step 8 — Set up hourly auto-sync (runs silently in background forever)
1. In the function dropdown, select **`createHourlyTrigger`**
2. Click **▶ Run**
3. Verify: left sidebar → clock icon (**Triggers**) → one entry for `syncToDeviceSheet` showing "Every hour"
4. Done — no buttons, no manual action ever again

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

## Part 3: Map Web Page (`index.html`) — Next Step

### Stack
| Library | Purpose | API key? |
|---|---|---|
| Leaflet.js | Interactive map with pins and route lines | No |
| PapaParse | Parse published CSV from Google Sheets | No |

Single HTML file, no build step, no backend server.

### Features

| Feature | Detail |
|---|---|
| Date picker | Filter stops to a selected day |
| Pins | One per stop, size proportional to dwell time |
| Popup | "Arrived 09:00 · Stayed 60 min · 61 points" |
| Travel route | Polyline connecting stops in time order |
| Sync button | Re-fetches CSV with `?t=timestamp` cache-bust |

### Page layout
```
[ Date: 2026-09-06 ▼ ]  [ ↺ Sync ]
┌──────────────────────────────────────────┐
│   MAP (Leaflet.js — full width)          │
│   ● Large pin = long stay (e.g. 2 hrs)  │
│   • Small pin = brief stop               │
│   ─── Grey line = travel route           │
│   Click any pin →                        │
│     "Arrived 09:00                       │
│      Stayed 2 hr 30 min                  │
│      61 GPS points"                      │
└──────────────────────────────────────────┘
[ Timeline: 09:00 (2h 30m) → 11:30 travelling → 12:00 (45m) → ... ]
```

---

## Verification Checklist

| Check | Expected result |
|---|---|
| First manual sync | Stop rows appear in device sheet row 3+ |
| Point_Count for 1-hour stay | ~60 |
| Dwell time | `Departed − Arrived` matches real time spent |
| Hourly trigger | Apps Script → Executions shows one run per hour |
| Sync button on sheet | New rows appear within seconds |
| Web page pins | Render over Bangalore (~12.94°N, 77.70°E) |
| Pin size | Larger for longer stays |
| Popup | Shows Arrived time, dwell duration, point count |
| Travel route | Polyline connects pins in chronological order |

---

## Notes

- **`doPost` stays unchanged** — the app continues logging raw GPS to the Main Sheet as before
- **Main sheet is never deleted** — it remains the raw source of truth / audit log
- **Accuracy 100m rows** are from Doze-mode GPS fallback (`PRIORITY_BALANCED_POWER_ACCURACY`) — still valid data
- **50m radius** is appropriate given the 10–100m GPS accuracy seen in the test data
- **Point_Count = 1** on the map = device was just passing through, not staying
- The device sheet tab name (`53934F61`) is the device identifier — no Device_ID column needed
