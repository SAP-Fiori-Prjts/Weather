package com.t.weatherapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

// ── Palette ───────────────────────────────────────────────────────────────────
private val GradientDayTop   = Color(0xFF1A3A6B)
private val GradientDayMid   = Color(0xFF1D4ED8)
private val GradientDayBot   = Color(0xFF0F172A)
private val GradientNightTop = Color(0xFF0A0F1E)
private val GradientNightMid = Color(0xFF0F1B35)
private val GradientNightBot = Color(0xFF050A14)
private val GradientCloudTop = Color(0xFF2C3E50)
private val GradientCloudMid = Color(0xFF3D5166)
private val GradientCloudBot = Color(0xFF1A252F)
private val CardBg           = Color(0x33FFFFFF)
private val CardBg2          = Color(0x22FFFFFF)
private val White            = Color.White
private val SubText          = Color(0xCCFFFFFF)
private val AccentBlue       = Color(0xFF60A5FA)
private val RiskGreen        = Color(0xFF4ADE80)
private val RiskYellow       = Color(0xFFFACC15)
private val RiskOrange       = Color(0xFFFB923C)
private val RiskRed          = Color(0xFFF87171)

@Composable
fun WeatherScreen(
    locationName: String,
    temperatureText: String,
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
    feelsLike: String,
    uvIndex: String,
    rainProbability: String,
    airQualityLabel: String,
    lastUpdated: String,
    isNightMode: Boolean,
    isPermissionGranted: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val gradientColors = when {
        isNightMode -> listOf(GradientNightTop, GradientNightMid, GradientNightBot)
        currentWeatherCode in listOf(
            45, 48, 51, 53, 55, 61, 63, 65, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99
        ) -> listOf(GradientCloudTop, GradientCloudMid, GradientCloudBot)
        else -> listOf(GradientDayTop, GradientDayMid, GradientDayBot)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(gradientColors))
    ) {
        // ── Permission screen ─────────────────────────────────────────────────
        if (!isPermissionGranted) {
            Column(
                modifier = Modifier.fillMaxSize().padding(36.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("⛅", fontSize = 72.sp)
                Spacer(Modifier.height(28.dp))
                Text("Weather", color = White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Grant location access to see real-time weather for your area.",
                    color = SubText, fontSize = 15.sp,
                    textAlign = TextAlign.Center, lineHeight = 22.sp
                )
                Spacer(Modifier.height(36.dp))
                Button(
                    onClick = onRequestPermissions,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Grant Location Permission", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            return
        }

        // ── Loading screen — show while first fetch is in progress ───────────
        if (hourlyForecast.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = White, strokeWidth = 3.dp, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(22.dp))
                Text(statusText, color = White, fontSize = 16.sp)
            }
            return
        }

        // ── Pull-to-refresh wrapper ───────────────────────────────────────────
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
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Spacer(Modifier.height(60.dp))

                // ── Hero section ─────────────────────────────────────────────
                // Location name — left-aligned, large
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📍", fontSize = 18.sp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = locationName,
                        color = White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.2.sp
                    )
                }
                Spacer(Modifier.height(16.dp))

                // Large weather icon — left aligned
                Text(weatherIcon(currentWeatherCode), fontSize = 72.sp)
                Spacer(Modifier.height(4.dp))

                // Temperature
                Text(
                    text = "$temperatureText°",
                    color = White,
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Thin,
                    lineHeight = 96.sp
                )

                // Condition
                Text(
                    text = statusText,
                    color = White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))

                // Last updated
                if (lastUpdated.isNotEmpty()) {
                    Text(
                        text = "Updated $lastUpdated",
                        color = SubText,
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.height(28.dp))

                // ── Sunrise / Sunset ─────────────────────────────────────────
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = CardBg)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp, horizontal = 28.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("🌅", fontSize = 28.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("Sunrise", color = SubText, fontSize = 12.sp)
                            Text(sunriseTime, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(52.dp)
                                .background(Color(0x44FFFFFF))
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("🌇", fontSize = 28.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("Sunset", color = SubText, fontSize = 12.sp)
                            Text(sunsetTime, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))

                // ── Hourly Forecast ──────────────────────────────────────────
                SectionLabel("HOURLY FORECAST")
                Spacer(Modifier.height(10.dp))
                val hourlyItems = (0 until 24).map { index ->
                    val absIndex = currentHour + index
                    Triple(
                        if (index == 0) "Now" else "${(currentHour + index) % 24}:00",
                        hourlyForecast.getOrElse(absIndex) { 20.0 }.toInt(),
                        hourlyWeatherCodes.getOrElse(absIndex) { currentWeatherCode }
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(hourlyItems) { (label, temp, code) ->
                        val isNow = label == "Now"
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isNow) AccentBlue.copy(alpha = 0.40f) else CardBg
                            ),
                            modifier = Modifier.width(68.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    label,
                                    color = if (isNow) White else SubText,
                                    fontSize = 11.sp,
                                    fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(weatherIcon(code), fontSize = 20.sp)
                                Spacer(Modifier.height(6.dp))
                                Text("$temp°", color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))

                // ── Current Conditions ───────────────────────────────────────
                SectionLabel("CURRENT CONDITIONS")
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(Modifier.weight(1f), "💨", "Wind", windSpeed, null)
                    StatTile(Modifier.weight(1f), "💧", "Humidity", humidity, null)
                    StatTile(Modifier.weight(1f), "🌧", "Rain", rainProbability, null)
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val uvInt = uvIndex.replace("°", "").toIntOrNull() ?: 0
                    StatTile(Modifier.weight(1f), "☀️", "UV Index", uvIndex, uvColor(uvInt))
                    StatTile(Modifier.weight(1f), "🌿", "Air Quality", airQualityLabel, aqiColor(airQualityLabel))
                    StatTile(Modifier.weight(1f), "🌡", "Feels Like", feelsLike, null)
                }
                Spacer(Modifier.height(22.dp))

                // ── 10-Day Forecast ──────────────────────────────────────────
                SectionLabel("10-DAY FORECAST")
                Spacer(Modifier.height(10.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = CardBg2)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        val cal = Calendar.getInstance()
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

                        for (i in 0 until 10) {
                            val code = dailyWeatherCodes.getOrElse(i) { 0 }
                            val minT = dailyMinTemps.getOrElse(i) { 0.0 }.toInt()
                            val maxT = dailyMaxTemps.getOrElse(i) { 0.0 }.toInt()
                            val barStart = ((minT - globalMin) / range).toFloat()
                            val barWidth = ((maxT - minT) / range).toFloat().coerceAtLeast(0.05f)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = dayLabels.getOrElse(i) { "Day $i" },
                                    color = White, fontSize = 14.sp,
                                    fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.width(80.dp)
                                )
                                Text(
                                    text = weatherIcon(code),
                                    fontSize = 20.sp,
                                    modifier = Modifier.width(30.dp)
                                )
                                Text(
                                    "$minT°",
                                    color = SubText, fontSize = 13.sp,
                                    modifier = Modifier.width(34.dp),
                                    textAlign = TextAlign.End
                                )
                                Spacer(Modifier.width(8.dp))
                                Canvas(modifier = Modifier.weight(1f).height(5.dp)) {
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.15f),
                                        size = Size(size.width, size.height),
                                        cornerRadius = CornerRadius(3f)
                                    )
                                    drawRoundRect(
                                        brush = Brush.horizontalGradient(
                                            listOf(Color(0xFF60A5FA), Color(0xFFF97316))
                                        ),
                                        topLeft = Offset(size.width * barStart, 0f),
                                        size = Size(size.width * barWidth, size.height),
                                        cornerRadius = CornerRadius(3f)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "$maxT°",
                                    color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(34.dp)
                                )
                            }
                            if (i < 9) HorizontalDivider(color = Color(0x18FFFFFF), thickness = 0.5.dp)
                        }
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

// ── Helper composables ────────────────────────────────────────────────────────

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = SubText,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp
    )
}

@Composable
private fun StatTile(
    modifier: Modifier,
    icon: String,
    label: String,
    value: String,
    riskColor: Color?
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg)
    ) {
        Column(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Text(icon, fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            Text(label, color = SubText, fontSize = 11.sp, letterSpacing = 0.3.sp)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (riskColor != null) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(riskColor, shape = RoundedCornerShape(50))
                    )
                }
            }
        }
    }
}

// ── Pure helpers ──────────────────────────────────────────────────────────────

private fun uvColor(uv: Int) = when {
    uv <= 2 -> RiskGreen
    uv <= 5 -> RiskYellow
    uv <= 7 -> RiskOrange
    else    -> RiskRed
}

private fun aqiColor(label: String) = when (label) {
    "Excellent", "Good" -> RiskGreen
    "Moderate"          -> RiskYellow
    "Poor"              -> RiskOrange
    else                -> RiskRed
}

private fun weatherIcon(code: Int): String = when (code) {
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
