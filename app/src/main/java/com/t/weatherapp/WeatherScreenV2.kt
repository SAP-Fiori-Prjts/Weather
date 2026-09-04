package com.t.weatherapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale

// ── V2 Palette ────────────────────────────────────────────────────────────────
// Condition-reactive gradient pairs
private val V2_ClearDay1   = Color(0xFF0A1628)
private val V2_ClearDay2   = Color(0xFF0D2952)
private val V2_ClearDay3   = Color(0xFF1A4A8A)
private val V2_Night1      = Color(0xFF050810)
private val V2_Night2      = Color(0xFF080D1C)
private val V2_Night3      = Color(0xFF0C1428)
private val V2_Cloudy1     = Color(0xFF111820)
private val V2_Cloudy2     = Color(0xFF1C2B38)
private val V2_Cloudy3     = Color(0xFF243444)
private val V2_Rain1       = Color(0xFF0A1020)
private val V2_Rain2       = Color(0xFF0E1A2E)
private val V2_Rain3       = Color(0xFF152438)

// Glass surface
private val GlassCard      = Color(0x14FFFFFF)   // 8% white
private val GlassBorder    = Color(0x26FFFFFF)   // 15% white
private val GlassCard2     = Color(0x0DFFFFFF)   // 5% white — subtler
private val V2White        = Color.White
private val V2Sub          = Color(0xAAFFFFFF)   // 67% white
private val V2Dim          = Color(0x66FFFFFF)   // 40% white
private val V2Accent       = Color(0xFF60A5FA)   // blue accent
private val V2Amber        = Color(0xFFF59E0B)
private val V2Red          = Color(0xFFEF4444)
private val V2Green        = Color(0xFF4ADE80)
private val V2Yellow       = Color(0xFFFACC15)
private val V2Orange       = Color(0xFFFB923C)
private val V2Cyan         = Color(0xFF67E8F9)
private val V2BlueLight    = Color(0xFF93C5FD)
private val V2BlueMid      = Color(0xFF3B82F6)

private val V2_AQI_LABELS  = setOf("Excellent", "Good", "Moderate", "Poor", "Hazardous")

private val GlassShape     = RoundedCornerShape(24.dp)
private val PillShape      = RoundedCornerShape(50.dp)

// ── Top-level composable — same signature as WeatherScreen ───────────────────
@Composable
fun WeatherScreenV2(
    locationName: String,
    currentTempC: Double,
    feelsLikeC: Double,
    isCelsius: Boolean,
    statusText: String,
    hourlyForecast: List<Double>,
    hourlyWeatherCodes: List<Int>,
    dailyWeatherCodes: List<Int>,
    dailyMinTemps: List<Double>,
    dailyMaxTemps: List<Double>,
    currentHour: Int,
    sunriseTime: String,
    sunsetTime: String,
    currentWeatherCode: Int,
    windSpeed: String,
    humidity: String,
    uvIndex: String,
    rainProbability: String,
    airQualityLabel: String,
    lastUpdated: String,
    lastFetchTimestamp: Long,
    isNightMode: Boolean,
    isPermissionGranted: Boolean,
    isPermissionPermanentlyDenied: Boolean,
    isOffline: Boolean,
    isBackgroundPermissionMissing: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onToggleUnit: () -> Unit,
    onShare: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissBackgroundBanner: () -> Unit
) {
    val isRainy = currentWeatherCode in listOf(51,53,55,61,63,65,71,73,75,77,80,81,82,85,86,95,96,99)
    val isCloudy = currentWeatherCode in listOf(2,3,45,48)

    val bgColors = when {
        isNightMode          -> listOf(V2_Night1, V2_Night2, V2_Night3)
        isRainy              -> listOf(V2_Rain1, V2_Rain2, V2_Rain3)
        isCloudy             -> listOf(V2_Cloudy1, V2_Cloudy2, V2_Cloudy3)
        else                 -> listOf(V2_ClearDay1, V2_ClearDay2, V2_ClearDay3)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(bgColors))
    ) {
        // ── Permission screen ─────────────────────────────────────────────────
        if (!isPermissionGranted) {
            V2PermissionScreen(
                isPermanentlyDenied = isPermissionPermanentlyDenied,
                onRequestPermissions = onRequestPermissions,
                onOpenSettings = onOpenSettings
            )
            return
        }

        // ── Loading / error screen ────────────────────────────────────────────
        if (hourlyForecast.isEmpty()) {
            if (isRefreshing) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        color = V2White, strokeWidth = 2.dp,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(statusText, color = V2Sub, fontSize = 15.sp)
                }
            } else {
                V2ErrorScreen(isOffline = isOffline, onRetry = onRefresh)
            }
            return
        }

        // ── Main scrollable content ───────────────────────────────────────────
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Spacer(Modifier.height(56.dp))

                // ── Top bar: location + chips ─────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("📍", fontSize = 14.sp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = locationName,
                        color = V2White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    V2GhostChip(text = if (isCelsius) "°C" else "°F", onClick = onToggleUnit)
                    Spacer(Modifier.width(8.dp))
                    V2GhostChip(text = "Share", onClick = onShare)
                }
                Spacer(Modifier.height(12.dp))

                // ── Banners ───────────────────────────────────────────────────
                if (isOffline) {
                    V2Banner("📵", "No internet — showing last saved data", V2Red)
                    Spacer(Modifier.height(10.dp))
                }
                val isStale = lastFetchTimestamp > 0 &&
                    (System.currentTimeMillis() - lastFetchTimestamp) > 3_600_000L
                if (isStale && !isOffline) {
                    val h = ((System.currentTimeMillis() - lastFetchTimestamp) / 3_600_000L).toInt()
                    V2Banner("⏱", "Data is ${h}h old — pull to refresh", V2Amber)
                    Spacer(Modifier.height(10.dp))
                }
                if (isBackgroundPermissionMissing) {
                    V2DismissableBanner(
                        icon = "📍",
                        message = "Allow 'all the time' location in Settings for background GPS logging",
                        actionLabel = "Open Settings",
                        onAction = onOpenSettings,
                        onDismiss = onDismissBackgroundBanner
                    )
                    Spacer(Modifier.height(10.dp))
                }

                // ── Hero ──────────────────────────────────────────────────────
                Spacer(Modifier.height(24.dp))
                // Large ambient weather emoji watermark
                Box(contentAlignment = Alignment.BottomEnd, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        v2WeatherIcon(currentWeatherCode),
                        fontSize = 120.sp,
                        color = V2White.copy(alpha = 0.12f),
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                    Column(modifier = Modifier.align(Alignment.CenterStart)) {
                        Text(
                            text = "${toDisplayTempValue(currentTempC, isCelsius)}°",
                            color = V2White,
                            fontSize = 88.sp,
                            fontWeight = FontWeight.Thin,
                            lineHeight = 88.sp
                        )
                        Text(
                            statusText,
                            color = V2Sub,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Normal,
                            fontStyle = FontStyle.Italic
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Feels ${toDisplayTempValue(feelsLikeC, isCelsius)}°  •  Updated $lastUpdated",
                            color = V2Dim,
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))

                // ── Sunrise / Sunset glass pill ───────────────────────────────
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(PillShape)
                        .background(GlassCard)
                        .border(0.5.dp, GlassBorder, PillShape)
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🌅", fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Sunrise", color = V2Dim, fontSize = 11.sp)
                            Text(sunriseTime, color = V2White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    // Arc between sunrise and sunset
                    Canvas(modifier = Modifier.size(40.dp, 20.dp)) {
                        drawArc(
                            color = Color.White.copy(alpha = 0.2f),
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = false,
                            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                        // Sun dot position based on actual sunrise/sunset times
                        val sunriseMin = parseSunTimeToMinutes(sunriseTime)
                        val sunsetMin  = parseSunTimeToMinutes(sunsetTime)
                        val nowMin     = currentHour * 60
                        val progress   = if (sunsetMin > sunriseMin) {
                            ((nowMin - sunriseMin).toFloat() / (sunsetMin - sunriseMin)).coerceIn(0f, 1f)
                        } else {
                            (currentHour - 6).coerceIn(0, 12) / 12f
                        }
                        val angle = (180 + progress * 180).toDouble()
                        val cx = size.width / 2 + (size.width / 2) * kotlin.math.cos(Math.toRadians(angle)).toFloat()
                        val cy = size.height / 2 + (size.height / 2) * kotlin.math.sin(Math.toRadians(angle)).toFloat()
                        drawCircle(color = V2Amber, radius = 4.dp.toPx(), center = Offset(cx, cy))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Sunset", color = V2Dim, fontSize = 11.sp)
                            Text(sunsetTime, color = V2White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("🌇", fontSize = 20.sp)
                    }
                }
                Spacer(Modifier.height(20.dp))

                // ── Hourly forecast glass card ────────────────────────────────
                V2SectionLabel("HOURLY FORECAST")
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(GlassShape)
                        .background(GlassCard)
                        .border(0.5.dp, GlassBorder, GlassShape)
                        .padding(vertical = 14.dp)
                ) {
                    val hourlyItems = (0 until 24).map { index ->
                        val absIndex = currentHour + index
                        Triple(
                            if (index == 0) "Now" else "${(currentHour + index) % 24}:00",
                            toDisplayTempValue(hourlyForecast.getOrElse(absIndex) { currentTempC }, isCelsius),
                            hourlyWeatherCodes.getOrElse(absIndex) { currentWeatherCode }
                        )
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        items(hourlyItems) { (label, temp, code) ->
                            val isNow = label == "Now"
                            Column(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(
                                        if (isNow) V2Accent.copy(alpha = 0.30f)
                                        else GlassCard2
                                    )
                                    .then(
                                        if (isNow) Modifier.border(0.5.dp, V2Accent.copy(0.6f), PillShape)
                                        else Modifier
                                    )
                                    .padding(horizontal = 10.dp, vertical = 12.dp)
                                    .width(52.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    label,
                                    color = if (isNow) V2White else V2Sub,
                                    fontSize = 10.sp,
                                    fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(v2WeatherIcon(code), fontSize = 18.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "$temp°",
                                    color = V2White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))

                // ── Bento stat grid ───────────────────────────────────────────
                V2SectionLabel("CONDITIONS")
                Spacer(Modifier.height(10.dp))

                val uvInt = uvIndex.toIntOrNull() ?: 0
                val humidityInt = humidity.replace("%", "").toIntOrNull() ?: 0
                val rainInt = rainProbability.replace("%", "").toIntOrNull() ?: 0

                // Row 1: Wind + Humidity
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Wind tile — with compass visual
                    V2BentoTile(modifier = Modifier.weight(1f).height(150.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column {
                                    Text("💨", fontSize = 20.sp)
                                    Spacer(Modifier.height(6.dp))
                                    Text("Wind", color = V2Dim, fontSize = 11.sp)
                                }
                                // Compass arrow
                                val dirDeg = parseWindDirectionDeg(windSpeed)
                                Canvas(modifier = Modifier.size(32.dp)) {
                                    val arrowLen = size.minDimension * 0.40f
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    // Track ring
                                    drawCircle(
                                        color = Color.White.copy(0.10f),
                                        radius = size.minDimension / 2f,
                                        style = Stroke(1.dp.toPx())
                                    )
                                    // Arrow
                                    val rad = Math.toRadians(dirDeg.toDouble() - 90.0)
                                    val tipX = cx + arrowLen * kotlin.math.cos(rad).toFloat()
                                    val tipY = cy + arrowLen * kotlin.math.sin(rad).toFloat()
                                    val tailX = cx - arrowLen * kotlin.math.cos(rad).toFloat()
                                    val tailY = cy - arrowLen * kotlin.math.sin(rad).toFloat()
                                    drawLine(
                                        color = V2Accent,
                                        start = Offset(tailX, tailY),
                                        end = Offset(tipX, tipY),
                                        strokeWidth = 2.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                    drawCircle(color = V2Accent, radius = 3.dp.toPx(), center = Offset(tipX, tipY))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(windSpeed, color = V2White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        }
                    }
                    // Humidity tile — with fill bar
                    V2BentoTile(modifier = Modifier.weight(1f).height(150.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Text("💧", fontSize = 20.sp)
                            Spacer(Modifier.height(6.dp))
                            Text("Humidity", color = V2Dim, fontSize = 11.sp)
                            Spacer(Modifier.weight(1f))
                            Text("$humidityInt%", color = V2White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            // fill bar — color shifts dry(orange) → normal(blue) → humid(cyan)
                            val humidBarColor = when {
                                humidityInt < 30 -> V2Orange
                                humidityInt < 60 -> V2Accent
                                else             -> V2Cyan
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(PillShape)
                                    .background(V2White.copy(0.12f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(humidityInt / 100f)
                                        .fillMaxHeight()
                                        .clip(PillShape)
                                        .background(
                                            Brush.horizontalGradient(listOf(humidBarColor, humidBarColor.copy(0.5f)))
                                        )
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                // Row 2: UV (arc gauge) + AQI + Rain
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // UV tile — arc gauge
                    V2BentoTile(modifier = Modifier.weight(1f).height(130.dp)) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("UV", color = V2Dim, fontSize = 11.sp)
                            Spacer(Modifier.height(4.dp))
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(54.dp)) {
                                Canvas(modifier = Modifier.size(54.dp)) {
                                    val stroke = 5.dp.toPx()
                                    drawArc(
                                        color = Color.White.copy(0.12f),
                                        startAngle = 150f, sweepAngle = 240f,
                                        useCenter = false,
                                        style = Stroke(stroke, cap = StrokeCap.Round)
                                    )
                                    val sweep = (uvInt / 11f).coerceIn(0f, 1f) * 240f
                                    drawArc(
                                        color = v2UvColor(uvInt),
                                        startAngle = 150f, sweepAngle = sweep,
                                        useCenter = false,
                                        style = Stroke(stroke, cap = StrokeCap.Round)
                                    )
                                    // Glowing dot at arc tip
                                    if (sweep > 0f) {
                                        val tipAngleDeg = 150.0 + sweep.toDouble()
                                        val r = (size.minDimension / 2f) - stroke / 2f
                                        val tipRad = Math.toRadians(tipAngleDeg)
                                        val dotX = size.width / 2f + r * kotlin.math.cos(tipRad).toFloat()
                                        val dotY = size.height / 2f + r * kotlin.math.sin(tipRad).toFloat()
                                        drawCircle(
                                            color = v2UvColor(uvInt).copy(alpha = 0.3f),
                                            radius = 6.dp.toPx(),
                                            center = Offset(dotX, dotY)
                                        )
                                        drawCircle(
                                            color = v2UvColor(uvInt),
                                            radius = 3.5.dp.toPx(),
                                            center = Offset(dotX, dotY)
                                        )
                                    }
                                }
                                Text(uvIndex, color = V2White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(v2UvLabel(uvInt), color = v2UvColor(uvInt), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    // AQI tile
                    V2BentoTile(modifier = Modifier.weight(1f).height(130.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Text("🌿", fontSize = 20.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("Air Quality", color = V2Dim, fontSize = 11.sp)
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val aqiColor = if (airQualityLabel in V2_AQI_LABELS) v2AqiColor(airQualityLabel) else null
                                if (aqiColor != null) {
                                    Box(Modifier.size(8.dp).background(aqiColor, CircleShape))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(airQualityLabel, color = V2White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    // Rain tile
                    V2BentoTile(modifier = Modifier.weight(1f).height(130.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Text("🌧", fontSize = 20.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("Rain", color = V2Dim, fontSize = 11.sp)
                            Spacer(Modifier.weight(1f))
                            Text("$rainInt%", color = V2White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(PillShape)
                                    .background(V2White.copy(0.12f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(rainInt / 100f)
                                        .fillMaxHeight()
                                        .clip(PillShape)
                                        .background(
                                            Brush.horizontalGradient(listOf(V2BlueLight, V2BlueMid))
                                        )
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                // Row 3: Feels Like + Condition
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    V2BentoTile(modifier = Modifier.weight(1.5f).height(90.dp)) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("🌡", fontSize = 24.sp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Feels Like", color = V2Dim, fontSize = 11.sp)
                                Text(
                                    "${toDisplayTempValue(feelsLikeC, isCelsius)}°",
                                    color = V2White,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    V2BentoTile(modifier = Modifier.weight(1f).height(90.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Text(v2WeatherIcon(currentWeatherCode), fontSize = 22.sp)
                            Spacer(Modifier.weight(1f))
                            Text(statusText, color = V2White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))

                // ── 10-day forecast glass card ────────────────────────────────
                V2SectionLabel("10-DAY FORECAST")
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(GlassShape)
                        .background(GlassCard)
                        .border(0.5.dp, GlassBorder, GlassShape)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    val dowNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
                    val dayLabels = (0 until 10).map { offset ->
                        when (offset) {
                            0 -> "Today"
                            1 -> "Tomorrow"
                            else -> {
                                val c = Calendar.getInstance()
                                c.add(Calendar.DAY_OF_YEAR, offset)
                                dowNames[c.get(Calendar.DAY_OF_WEEK) - 1]
                            }
                        }
                    }
                    val globalMin = dailyMinTemps.minOrNull() ?: 0.0
                    val globalMax = dailyMaxTemps.maxOrNull() ?: 40.0
                    val range = (globalMax - globalMin).coerceAtLeast(1.0)

                    Column {
                        for (i in 0 until 10) {
                            val code     = dailyWeatherCodes.getOrElse(i) { 0 }
                            val minC     = dailyMinTemps.getOrElse(i) { 0.0 }
                            val maxC     = dailyMaxTemps.getOrElse(i) { 0.0 }
                            val minT     = toDisplayTempValue(minC, isCelsius)
                            val maxT     = toDisplayTempValue(maxC, isCelsius)
                            val barStart = ((minC - globalMin) / range).toFloat()
                            val barWidth = ((maxC - minC) / range).toFloat().coerceAtLeast(0.05f)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (i == 0) Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(V2Accent.copy(alpha = 0.10f))
                                        else Modifier
                                    )
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    dayLabels.getOrElse(i) { "Day $i" },
                                    color = if (i == 0) V2White else V2Sub,
                                    fontSize = 13.sp,
                                    fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.width(78.dp)
                                )
                                Text(v2WeatherIcon(code), fontSize = 18.sp, modifier = Modifier.width(28.dp))
                                Text(
                                    "$minT°",
                                    color = V2Dim,
                                    fontSize = 12.sp,
                                    modifier = Modifier.width(30.dp),
                                    textAlign = TextAlign.End
                                )
                                Spacer(Modifier.width(8.dp))
                                Canvas(modifier = Modifier.weight(1f).height(4.dp)) {
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.10f),
                                        size = Size(size.width, size.height),
                                        cornerRadius = CornerRadius(4f)
                                    )
                                    drawRoundRect(
                                        brush = Brush.horizontalGradient(
                                            listOf(V2BlueLight, V2Orange)
                                        ),
                                        topLeft = Offset(size.width * barStart, 0f),
                                        size = Size(size.width * barWidth, size.height),
                                        cornerRadius = CornerRadius(4f)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "$maxT°",
                                    color = V2White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(30.dp)
                                )
                            }
                            if (i < 9) HorizontalDivider(
                                color = Color.White.copy(alpha = 0.06f),
                                thickness = 0.5.dp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

// ── Permission screen ─────────────────────────────────────────────────────────
@Composable
private fun V2PermissionScreen(
    isPermanentlyDenied: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("⛅", fontSize = 64.sp)
        Spacer(Modifier.height(24.dp))
        Text("Weather", color = V2White, fontSize = 30.sp, fontWeight = FontWeight.Light)
        Spacer(Modifier.height(12.dp))
        Text(
            if (isPermanentlyDenied)
                "Location access was blocked. Open Settings and allow location to continue."
            else
                "Grant location access to see real-time weather for your area.",
            color = V2Sub, fontSize = 14.sp,
            textAlign = TextAlign.Center, lineHeight = 22.sp
        )
        Spacer(Modifier.height(40.dp))
        Button(
            onClick = if (isPermanentlyDenied) onOpenSettings else onRequestPermissions,
            colors = ButtonDefaults.buttonColors(containerColor = GlassCard),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .border(0.5.dp, GlassBorder, PillShape),
            shape = PillShape
        ) {
            Text(
                if (isPermanentlyDenied) "Open Settings" else "Grant Permission",
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = V2White
            )
        }
    }
}

// ── Error screen ──────────────────────────────────────────────────────────────
@Composable
private fun V2ErrorScreen(isOffline: Boolean, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(if (isOffline) "📵" else "⚠️", fontSize = 56.sp)
        Spacer(Modifier.height(20.dp))
        Text(
            if (isOffline) "No Internet Connection" else "Could Not Load Weather",
            color = V2White, fontSize = 20.sp, fontWeight = FontWeight.Light,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (isOffline) "Turn on mobile data or Wi-Fi, then tap Retry."
            else "Check your connection and tap Retry.",
            color = V2Sub, fontSize = 14.sp,
            textAlign = TextAlign.Center, lineHeight = 22.sp
        )
        Spacer(Modifier.height(40.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = GlassCard),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .border(0.5.dp, GlassBorder, PillShape),
            shape = PillShape
        ) {
            Text("Retry", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = V2White)
        }
    }
}

// ── Reusable composables ──────────────────────────────────────────────────────

@Composable
private fun V2SectionLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(12.dp)
                .clip(PillShape)
                .background(V2Accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text, color = V2Dim, fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp
        )
    }
}

@Composable
private fun V2GhostChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(PillShape)
            .background(GlassCard)
            .border(0.5.dp, GlassBorder, PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(text, color = V2White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun V2BentoTile(modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .clip(GlassShape)
            .background(GlassCard)
            .border(0.5.dp, GlassBorder, GlassShape)
    ) {
        content()
    }
}

@Composable
private fun V2Banner(icon: String, message: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.18f))
            .border(0.5.dp, color.copy(0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 15.sp)
        Spacer(Modifier.width(10.dp))
        Text(message, color = V2White, fontSize = 13.sp)
    }
}

@Composable
private fun V2DismissableBanner(
    icon: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(V2Amber.copy(alpha = 0.18f))
            .border(0.5.dp, V2Amber.copy(0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 15.sp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(message, color = V2White, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(5.dp))
            Text(actionLabel, color = V2Amber, fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onAction))
        }
        Spacer(Modifier.width(8.dp))
        Text("✕", color = V2Dim, fontSize = 14.sp,
            modifier = Modifier.clickable(onClick = onDismiss))
    }
}

// ── Pure functions ────────────────────────────────────────────────────────────

private fun v2WeatherIcon(code: Int): String = when (code) {
    0           -> "☀️"
    1, 2        -> "⛅"
    3           -> "☁️"
    45, 48      -> "🌫️"
    51, 53, 55  -> "🌦️"
    61, 63, 65,
    80, 81, 82  -> "🌧️"
    71, 73, 75,
    77, 85, 86  -> "❄️"
    95, 96, 99  -> "⛈️"
    else        -> "🌤️"
}

private fun v2UvColor(uv: Int): Color = when {
    uv <= 2 -> V2Green
    uv <= 5 -> V2Yellow
    uv <= 7 -> V2Orange
    else    -> V2Red
}

private fun v2UvLabel(uv: Int): String = when {
    uv <= 2 -> "Low"
    uv <= 5 -> "Moderate"
    uv <= 7 -> "High"
    uv <= 10 -> "Very High"
    else    -> "Extreme"
}

private fun v2AqiColor(label: String): Color = when (label) {
    "Excellent", "Good" -> V2Green
    "Moderate"          -> V2Yellow
    "Poor"              -> V2Orange
    else                -> V2Red
}

// Parse "6:42 AM" / "6:42 am" → total minutes from midnight
private fun parseSunTimeToMinutes(time: String): Int {
    return try {
        val upper = time.uppercase(Locale.ENGLISH).trim()
        val isPm = upper.endsWith("PM")
        val digits = upper.replace("AM", "").replace("PM", "").trim()
        val parts = digits.split(":")
        var h = parts[0].toInt()
        val m = parts.getOrNull(1)?.toInt() ?: 0
        if (isPm && h != 12) h += 12
        if (!isPm && h == 12) h = 0
        h * 60 + m
    } catch (_: Exception) { -1 }
}

// Parse direction abbreviation from wind string like "24 km/h NE" → degrees
private fun parseWindDirectionDeg(windStr: String): Float {
    val dir = windStr.trim().split(" ").lastOrNull()?.uppercase(Locale.ENGLISH) ?: return 0f
    return when (dir) {
        "N"  -> 0f;   "NE" -> 45f;  "E"  -> 90f;  "SE" -> 135f
        "S"  -> 180f; "SW" -> 225f; "W"  -> 270f; "NW" -> 315f
        else -> 0f
    }
}
