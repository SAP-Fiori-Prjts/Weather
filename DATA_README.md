# GPS Track Dashboard — Data Pipeline & Map Web Page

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
  var others = deviceSS.getSheetByName('Others');
  if (!others) {
    others = deviceSS.insertSheet('Others');
    others.appendRow(['Arrived','Departed','Latitude','Longitude','Accuracy_avg','Point_Count','Device_ID']);
  }
  return others;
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
      rowIndex: j + 1  // 1-based row number in main sheet
    });
  }

  var totalStops = 0;
  var rowsToDelete = [];  // main-sheet rows that are safe to delete after a successful write

  for (var t in byToken) {
    var tab = getOrCreateTab(deviceSS, t);
    var isOthers = (tab.getName() === 'Others');

    // Find last written data row — delete it so the open stop gets reprocessed correctly
    var lastWritten = getLastDataRow(tab);
    var reprocessFrom = null;
    if (lastWritten) {
      reprocessFrom = new Date(lastWritten.data[0]);
      tab.deleteRow(lastWritten.rowIndex);
      Logger.log('Reprocessing ' + t + ' from: ' + reprocessFrom);
    }

    // Sort ascending by timestamp — keep allRaws for deletion tracking
    var allRaws = byToken[t].sort(function(a, b) { return a.ts - b.ts; });
    var raws = reprocessFrom
      ? allRaws.filter(function(p) { return p.ts >= reprocessFrom; })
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

      // Queue rows for deletion from main sheet.
      // Use allRaws (not raws) so pre-reprocessFrom rows are also deleted.
      // Rows belonging to the last (open) stop are kept — they'll be reprocessed next sync.
      var lastStopArrived = stops[stops.length - 1].arrived;
      var deletedCount = 0;
      for (var r = 0; r < allRaws.length; r++) {
        if (allRaws[r].ts < lastStopArrived) {
          rowsToDelete.push(allRaws[r].rowIndex);
          deletedCount++;
        }
      }
      Logger.log('Tab ' + t + ': wrote ' + stops.length + ' stops, queued ' + deletedCount + ' main-sheet rows for deletion');

    } catch (e) {
      Logger.log('ERROR writing tab ' + t + ': ' + e.message + ' — skipping deletion for this device');
    }
  }

  Logger.log('Total stops written: ' + totalStops);

  // Delete processed rows from main sheet — dedupe, then bottom-to-top
  if (rowsToDelete.length > 0) {
    // Deduplicate
    var seen = {};
    var unique = [];
    for (var d = 0; d < rowsToDelete.length; d++) {
      if (!seen[rowsToDelete[d]]) { seen[rowsToDelete[d]] = true; unique.push(rowsToDelete[d]); }
    }
    unique.sort(function(a, b) { return b - a; }); // descending — bottom-to-top

    var deleted = 0, skipped = 0;
    for (var d = 0; d < unique.length; d++) {
      try {
        if (unique[d] > 2 && unique[d] <= mainSheet.getLastRow()) {
          mainSheet.deleteRow(unique[d]);
          deleted++;
        } else {
          skipped++;
          Logger.log('Skip row ' + unique[d] + ' — out of range (lastRow=' + mainSheet.getLastRow() + ')');
        }
      } catch (e) {
        skipped++;
        Logger.log('Skip row ' + unique[d] + ': ' + e.message);
      }
    }
    Logger.log('Main sheet: deleted=' + deleted + ' skipped=' + skipped);
  }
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
