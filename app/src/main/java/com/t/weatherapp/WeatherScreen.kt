package com.t.weatherapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    val bgColor = if (isNightMode) Color(0xFF1E293B)
                  else if (currentWeatherCode == 0) Color(0xFF5A8FC2)
                  else Color(0xFF4B6E91)

    // Always show the full screen — never gate on data availability
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1E293B))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(48.dp))

            Text(
                text = locationName,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (hourlyForecast.isEmpty()) {
                Spacer(modifier = Modifier.height(40.dp))
                CircularProgressIndicator(color = Color.White)
                Spacer(modifier = Modifier.height(16.dp))
                Text(text = statusText, color = Color.White, fontSize = 14.sp)
                if (!isPermissionGranted) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(onClick = onRequestPermissions) {
                        Text("Grant Location Permission")
                    }
                }
            } else {
                Text(
                    text = "$temperatureText°",
                    color = Color.White,
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Thin
                )
                Text(text = statusText, color = Color.White, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(20.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0x26FFFFFF))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Text(text = "🌅 Sunrise: $sunriseTime", color = Color.White)
                        Text(text = "🌇 Sunset: $sunsetTime", color = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                // Hourly forecast
                val hourlyItems = (0 until 12).map { index ->
                    val h = (currentHour + index) % 24
                    val t = if (hourlyForecast.size > h) hourlyForecast[h].toInt() else 20
                    Pair(h, t)
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(hourlyItems) { (hour, temp) ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF)),
                            modifier = Modifier.width(65.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(text = "$hour:00", color = Color.White, fontSize = 12.sp)
                                Text(text = "$temp°", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                // Stats grid
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatCard(modifier = Modifier.weight(1f), label = "Wind: $windSpeed")
                        StatCard(modifier = Modifier.weight(1f), label = "Humidity: $humidity")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatCard(modifier = Modifier.weight(1f), label = "Feels: $feelsLike")
                        StatCard(modifier = Modifier.weight(1f), label = "Rain: $rainProbability")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatCard(modifier = Modifier.weight(1f), label = "UV: $uvIndex")
                        StatCard(modifier = Modifier.weight(1f), label = "AQI: $airQualityLabel")
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                // 7-day forecast (API provides 168h = 7 days)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0x40FFFFFF))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("📅 7-Day Forecast", color = Color.White, fontWeight = FontWeight.Bold)
                        for (i in 0 until 7) {
                            val baseIndex = i * 24
                            val temp = if (hourlyForecast.size > baseIndex) hourlyForecast[baseIndex].toInt() else 20
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Day $i", color = Color.White)
                                Text("$temp°", color = Color.White)
                                Canvas(
                                    modifier = Modifier
                                        .width(100.dp)
                                        .height(4.dp)
                                        .align(Alignment.CenterVertically)
                                ) {
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.3f),
                                        size = Size(size.width, size.height),
                                        cornerRadius = CornerRadius(2f, 2f)
                                    )
                                    drawRoundRect(
                                        color = Color(0xFF62A2E9),
                                        topLeft = Offset(size.width * 0.2f, 0f),
                                        size = Size(size.width * 0.6f, size.height),
                                        cornerRadius = CornerRadius(2f, 2f)
                                    )
                                }
                            }
                        }
                    }
                }

                if (!isPermissionGranted) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
                        Text("Grant Location Permission")
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun StatCard(modifier: Modifier = Modifier, label: String) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF))
    ) {
        Text(label, color = Color.White, modifier = Modifier.padding(12.dp), fontSize = 13.sp)
    }
}
