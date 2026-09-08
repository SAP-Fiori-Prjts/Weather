# GPS Track Dashboard — Data Pipeline & Map Web Page

## Overview..

The Android Weather App logs GPS coordinates to a **Main Google Sheet** via a Google Apps Script
`doPost` endpoint every ~60 seconds. This document covers:

1. How raw GPS data flows from the app to a per-device Google Sheet
2. How duplicate and redundant data is handled
3. The structure of the device sheet
4. How a standalone web page renders the map with stops, dwell time, and travel route

No changes to the Android app are required for any of this.

---

## Architecture

```
Android App
    │  POST JSON every ~60s
    ▼
Main Google Sheet  (raw log — source of truth)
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
- Deduplicate raw data on **Timestamp only** — same timestamp = retry duplicate, safe to skip
- **Never** deduplicate on Latitude/Longitude — same coords at different times = valid dwell time data

---

## Part 1: Apps Script (on the Main Google Sheet)

Open via: **Extensions → Apps Script** in the Main Sheet.

### Configuration
```javascript
var DEVICE_SHEET_ID = 'PASTE_DEVICE_SPREADSHEET_ID_HERE'; // from the URL of the device spreadsheet
var RADIUS_METERS   = 50; // points within this distance are merged into one stop
```

### Helper: `haversineMeters(lat1, lon1, lat2, lon2)`
Calculates straight-line distance between two GPS coordinates in metres.

```javascript
function haversineMeters(lat1, lon1, lat2, lon2) {
  var R = 6371000, dLat = (lat2-lat1)*Math.PI/180, dLon = (lon2-lon1)*Math.PI/180;
  var a = Math.sin(dLat/2)*Math.sin(dLat/2) +
          Math.cos(lat1*Math.PI/180)*Math.cos(lat2*Math.PI/180)*Math.sin(dLon/2)*Math.sin(dLon/2);
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1-a));
}
```

### Main function: `syncToDeviceSheet()`
Reads new raw rows from Main, merges consecutive points within 50m into stop rows, writes to device sheet.
Extends the last open stop if new points are still at the same location.

```javascript
function syncToDeviceSheet() {
  var mainSheet = SpreadsheetApp.getActiveSpreadsheet().getSheets()[0];
  var rows = mainSheet.getDataRange().getValues();
  if (rows.length <= 1) return;

  var deviceSS = SpreadsheetApp.openById(DEVICE_SHEET_ID);
  var deviceSheet = deviceSS.getSheetByName('53934F61');
  if (!deviceSheet) {
    deviceSheet = deviceSS.insertSheet('53934F61');
    // Row 1: metadata (written once, never overwritten)
    deviceSheet.appendRow(['Device: Samsung SM-G781B', 'ID: 53934F61', 'Owner:', 'Created: ' + new Date().toISOString().slice(0,10)]);
    // Row 2: column headers
    deviceSheet.appendRow(['Arrived','Departed','Latitude','Longitude','Accuracy_avg','Point_Count']);
  }

  // Get last synced timestamp to avoid reprocessing already-synced data
  var existingRows = deviceSheet.getDataRange().getValues();
  var lastDeparted = existingRows.length > 2 ? existingRows[existingRows.length-1][1] : null;

  // Filter main rows to only new entries, sort by timestamp ascending
  var newRaws = [];
  for (var j = 1; j < rows.length; j++) {
    var ts = new Date(rows[j][0]);
    if (!lastDeparted || ts > new Date(lastDeparted)) {
      newRaws.push({ ts: ts, lat: rows[j][1], lon: rows[j][2], acc: rows[j][4] });
    }
  }
  if (!newRaws.length) { Logger.log('Nothing new to sync'); return; }
  newRaws.sort(function(a,b){ return a.ts - b.ts; });

  // Get last open stop from device sheet (may need to extend it with new points)
  var lastRow = existingRows.length > 2 ? existingRows[existingRows.length-1] : null;
  var openStop = lastRow ? {
    arrived: lastRow[0], departed: lastRow[1],
    lat: lastRow[2], lon: lastRow[3],
    accSum: lastRow[4], count: lastRow[5],
    rowIndex: existingRows.length
  } : null;

  var newStops = [];
  for (var k = 0; k < newRaws.length; k++) {
    var p = newRaws[k];
    if (openStop && haversineMeters(openStop.lat, openStop.lon, p.lat, p.lon) <= RADIUS_METERS) {
      // Still at same location — extend the current stop
      openStop.departed = p.ts;
      openStop.accSum = ((openStop.accSum * openStop.count) + p.acc) / (openStop.count + 1);
      openStop.count++;
    } else {
      // Moved to a new location — close current stop, start new one
      if (openStop) newStops.push(openStop);
      openStop = { arrived: p.ts, departed: p.ts, lat: p.lat, lon: p.lon, accSum: p.acc, count: 1, rowIndex: null };
    }
  }
  if (openStop) newStops.push(openStop);

  // Write: update last existing row if extended, append all new stops
  for (var s = 0; s < newStops.length; s++) {
    var st = newStops[s];
    var rowData = [st.arrived, st.departed, st.lat, st.lon, Math.round(st.accSum*10)/10, st.count];
    if (s === 0 && st.rowIndex) {
      deviceSheet.getRange(st.rowIndex, 1, 1, 6).setValues([rowData]); // update in place
    } else {
      deviceSheet.appendRow(rowData);
    }
  }
  Logger.log('Stops written: ' + newStops.length);
}
```

### Hourly trigger: `createHourlyTrigger()`
Run this **once** from the Apps Script editor. After that, `syncToDeviceSheet()` runs automatically every hour.

```javascript
function createHourlyTrigger() {
  ScriptApp.newTrigger('syncToDeviceSheet')
    .timeBased().everyHours(1).create();
}
```

### Sync button on the Main Sheet
1. In the Main Sheet: **Insert → Drawing → + (shape/button)** → draw a button → Save and Close
2. Click the 3-dot menu on the drawing → **Assign script** → type `syncToDeviceSheet`
3. Clicking the button triggers an immediate sync at any time

---

## Part 2: Device Sheet Structure

**File:** Separate Google Spreadsheet (not a tab in the Main Sheet)
**Tab name:** `53934F61` (the Device ID — acts as the device identifier, no Device_ID column needed)

### Row layout

**Row 1 — Device metadata** (written once when sheet is created, never modified):

| A | B | C | D |
|---|---|---|---|
| Device: Samsung SM-G781B | ID: 53934F61 | Owner: (your name) | Created: 2026-09-07 |

**Row 2 — Column headers:**

| A: Arrived | B: Departed | C: Latitude | D: Longitude | E: Accuracy_avg | F: Point_Count |
|---|---|---|---|---|---|

**Row 3+ — One row per stop (compressed):**

| 2026-09-06 09:00:00 | 2026-09-06 10:00:45 | 12.9466454 | 77.7092557 | 14.3 | 61 |

### Column definitions

| Column | Description |
|---|---|
| Arrived | Timestamp of first raw point at this location |
| Departed | Timestamp of last raw point before moving away |
| Latitude | Average latitude of all points in this stop |
| Longitude | Average longitude of all points in this stop |
| Accuracy_avg | Rolling average GPS accuracy in metres (10–20m = good GPS fix, 100m = WiFi/cell fallback) |
| Point_Count | Number of raw points merged. ~60 per hour. High count = reliable long stay |

**Dwell time** = `Departed − Arrived` (no extra computation needed)

### Publish the sheet for web page access

1. In the device spreadsheet: **File → Share → Publish to web**
2. Select sheet `53934F61` → format **CSV** → click **Publish**
3. Copy the URL — this is what `index.html` uses to fetch data
4. The web page skips Row 1 (metadata), uses Row 2 as headers, reads data from Row 3 onwards
5. No API key required — the published CSV URL is public read-only

---

## Part 3: Map Web Page (`index.html`)

### Stack
| Library | Purpose | API key needed? |
|---|---|---|
| Leaflet.js | Interactive map with pins and route lines | No |
| PapaParse | Parse the published CSV from Google Sheets | No |

Single HTML file, no build step, no backend server.

### Features

| Feature | Implementation |
|---|---|
| Date picker | Filters stops to a selected day |
| Pins | One pin per stop row; pin size proportional to dwell time |
| Pin popup | "Arrived 09:00 · Stayed 60 min · 61 points" |
| Travel route | Grey polyline connecting stops in chronological order |
| Sync button | Re-fetches the CSV with `?t=<timestamp>` to bypass cache |

### Page layout

```
[ Date: 2026-09-06 ▼ ]  [ ↺ Sync ]
┌──────────────────────────────────────────┐
│                                          │
│   MAP (Leaflet.js — full width)          │
│                                          │
│   ● Large pin = long stay (e.g. 2 hrs)  │
│   • Small pin = brief stop               │
│   ─── Grey line = travel route           │
│                                          │
│   Click any pin →                        │
│     "Arrived 09:00                       │
│      Stayed 2 hr 30 min                  │
│      61 GPS points"                      │
│                                          │
└──────────────────────────────────────────┘
[ Timeline: 09:00 (2h 30m) → 11:30 (travelling) → 12:00 (45m) → ... ]
```

### CSV parsing — skip metadata row
```javascript
Papa.parse(CSV_URL + '?t=' + Date.now(), {
  download: true,
  skipEmptyLines: true,
  complete: function(results) {
    var rows = results.data;
    // rows[0] = metadata (skip), rows[1] = headers (skip), rows[2+] = stops
    var stops = rows.slice(2).map(function(r) {
      return {
        arrived:    new Date(r[0]),
        departed:   new Date(r[1]),
        lat:        parseFloat(r[2]),
        lon:        parseFloat(r[3]),
        accuracy:   parseFloat(r[4]),
        pointCount: parseInt(r[5])
      };
    });
    renderMap(stops);
  }
});
```

---

## Build Order

1. **Apps Script setup**
   - Open Main Sheet → Extensions → Apps Script
   - Paste full script (haversineMeters + syncToDeviceSheet + createHourlyTrigger)
   - Set `DEVICE_SHEET_ID` to the ID from the device spreadsheet URL
   - Run `syncToDeviceSheet()` manually once → check Logs → verify rows appear in device sheet
   - Run `createHourlyTrigger()` once → hourly sync is now active

2. **Device sheet verification**
   - Row 3 should show `Arrived / Departed / Lat / Lon / Accuracy / Count`
   - `Point_Count` ~60 for a 1-hour stay confirms compression is working

3. **Publish device sheet**
   - File → Share → Publish to web → Sheet `53934F61` → CSV → copy URL

4. **Build web page**
   - Create `index.html`, paste the CSV URL inside
   - Open in browser → map should render pins over Bangalore
   - Click pins → verify dwell time popup
   - Click Sync button → map refreshes with latest data

---

## Verification Checklist

| Check | Expected result |
|---|---|
| Manual sync click | New stop rows appear in device sheet within seconds |
| Hourly auto-sync | Apps Script → Executions shows one run per hour |
| Point_Count for 1-hour stay | ~60 (one raw point per minute) |
| Dwell time accuracy | `Departed − Arrived` matches actual time spent |
| Web page pins | Render over Bangalore (~12.94°N, 77.70°E) |
| Pin size | Larger for longer stays |
| Popup | Shows Arrived, dwell time, and point count |
| Travel route | Polyline connects pins in time order |
| Sync button | Fetches fresh CSV, map updates without page reload |
| 100m accuracy rows | Still kept — these are Doze/WiFi fallback points, valid data |

---

## Notes

- **Main sheet is never deleted** — it remains the raw source of truth
- **Accuracy 100m rows** in the main sheet are from `PRIORITY_BALANCED_POWER_ACCURACY` GPS fallback
  (used when the phone is in Doze mode / screen locked). Still valid location data, just less precise.
- **50m radius** is appropriate given the 10–100m GPS accuracy range in the test data
- **Point_Count = 1** rows on the map mean the device was just passing through (single ping), not staying
- The device sheet tab name (`53934F61`) is the authoritative device identifier — no Device_ID column needed
