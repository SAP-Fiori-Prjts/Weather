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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

private val BgNight   = Color(0xFF0F172A)
private val BgDay     = Color(0xFF1D4ED8)
private val BgCloudy  = Color(0xFF334155)
private val CardBg    = Color(0x33FFFFFF)
private val CardBg2   = Color(0x22FFFFFF)
private val White     = Color.White
private val SubText   = Color(0xCCFFFFFF)

@Composable
fun WeatherScreen(
    locationName: String,
    temperatureText: String,
    statusText: String,
    hourlyForecast: List<Double>,
    dailyWeatherCodes: List<Int>,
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
    isNightMode: Boolean,
    isPermissionGranted: Boolean,
    onRequestPermissions: () -> Unit
) {
    val bgColor = when {
        isNightMode -> BgNight
        currentWeatherCode == 0 -> BgDay
        currentWeatherCode in listOf(45, 48, 51, 53, 55, 61, 63, 65, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99) -> BgCloudy
        else -> BgDay
    }

    Box(
        modifier = Modifier.fillMaxSize().background(bgColor)
    ) {
        if (!isPermissionGranted) {
            // Permission screen
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🌤", fontSize = 64.sp)
                Spacer(Modifier.height(24.dp))
                Text("Weather App", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Location access is needed to show weather for your area.",
                    color = SubText, fontSize = 15.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(32.dp))
                Button(
                    onClick = onRequestPermissions,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6)),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Grant Location Permission", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            return
        }

        if (hourlyForecast.isEmpty()) {
            // Loading screen
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = White, strokeWidth = 3.dp, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(20.dp))
                Text(statusText, color = White, fontSize = 15.sp)
            }
            return
        }

        // Main weather screen
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(52.dp))

            // Location
            Text(
                text = locationName,
                color = White,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))

            // Big temperature
            Text(
                text = "$temperatureText°",
                color = White,
                fontSize = 88.sp,
                fontWeight = FontWeight.Thin,
                lineHeight = 88.sp
            )

            // Condition label
            Text(
                text = statusText,
                color = SubText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(6.dp))

            // Feels like + humidity inline
            Text(
                text = "Feels like $feelsLike  •  Humidity $humidity",
                color = SubText,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(24.dp))

            // Sunrise / Sunset card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardBg)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🌅", fontSize = 22.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Sunrise", color = SubText, fontSize = 12.sp)
                        Text(sunriseTime, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Divider(
                        modifier = Modifier.height(50.dp).width(1.dp).align(Alignment.CenterVertically),
                        color = Color(0x44FFFFFF)
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🌇", fontSize = 22.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Sunset", color = SubText, fontSize = 12.sp)
                        Text(sunsetTime, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // Hourly forecast
            SectionLabel("Hourly Forecast")
            Spacer(Modifier.height(8.dp))
            val hourlyItems = (0 until 24).map { index ->
                val h = (currentHour + index) % 24
                Pair(h, hourlyForecast.getOrElse(currentHour + index) { hourlyForecast.getOrElse(h) { 20.0 } }.toInt())
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(hourlyItems) { (hour, temp) ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        modifier = Modifier.width(62.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("$hour:00", color = SubText, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(weatherIcon(0), fontSize = 18.sp)
                            Spacer(Modifier.height(6.dp))
                            Text("$temp°", color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // Stats grid
            SectionLabel("Current Conditions")
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(Modifier.weight(1f), "💨", "Wind", windSpeed)
                StatTile(Modifier.weight(1f), "💧", "Humidity", humidity)
                StatTile(Modifier.weight(1f), "🌧", "Rain", rainProbability)
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(Modifier.weight(1f), "🌡", "Feels Like", feelsLike)
                StatTile(Modifier.weight(1f), "☀️", "UV Index", uvIndex)
                StatTile(Modifier.weight(1f), "🌿", "Air Quality", airQualityLabel)
            }
            Spacer(Modifier.height(16.dp))

            // 7-day forecast
            SectionLabel("7-Day Forecast")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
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
                                cal.add(Calendar.DAY_OF_YEAR, if (offset == 2) 2 else 1)
                                dowNames[cal.get(Calendar.DAY_OF_WEEK) - 1]
                            }
                        }
                    }
                    for (i in 0 until 10) {
                        val temp = hourlyForecast.getOrElse(i * 24) { 20.0 }.toInt()
                        val code = dailyWeatherCodes.getOrElse(i) { 0 }
                        val minTemp = (temp - 4)
                        val maxTemp = (temp + 4)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = dayLabels.getOrElse(i) { "Day $i" },
                                color = White, fontSize = 14.sp,
                                modifier = Modifier.width(70.dp)
                            )
                            Text(
                                text = weatherIcon(code),
                                fontSize = 20.sp,
                                modifier = Modifier.width(32.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            Text("$minTemp°", color = SubText, fontSize = 13.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                            Spacer(Modifier.width(8.dp))
                            Canvas(modifier = Modifier.width(80.dp).height(4.dp)) {
                                drawRoundRect(color = Color.White.copy(alpha = 0.25f), size = Size(size.width, size.height), cornerRadius = CornerRadius(2f))
                                drawRoundRect(color = Color(0xFF60A5FA), topLeft = Offset(size.width * 0.2f, 0f), size = Size(size.width * 0.6f, size.height), cornerRadius = CornerRadius(2f))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("$maxTemp°", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                        }
                        if (i < 9) Divider(color = Color(0x22FFFFFF), thickness = 0.5.dp)
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(text, color = SubText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun StatTile(modifier: Modifier, icon: String, label: String, value: String) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg)
    ) {
        Column(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Text(icon, fontSize = 20.sp)
            Spacer(Modifier.height(6.dp))
            Text(label, color = SubText, fontSize = 11.sp)
            Spacer(Modifier.height(2.dp))
            Text(value, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun weatherIcon(code: Int): String = when (code) {
    0 -> "☀️"
    1, 2 -> "⛅"
    3 -> "☁️"
    45, 48 -> "🌫"
    51, 53, 55, 61, 63, 65, 80, 81, 82 -> "🌧"
    71, 73, 75, 77, 85, 86 -> "❄️"
    95, 96, 99 -> "⛈"
    else -> "🌤"
}
