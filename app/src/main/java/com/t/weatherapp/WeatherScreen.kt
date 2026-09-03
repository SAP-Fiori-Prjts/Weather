package com.t.weatherapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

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
    // Safe initialization guard block to stop black screen lockups
    if (hourlyForecast.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF1E293B)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White)
                Spacer(modifier = Modifier.height(16.dp))
                Text(text = statusText, color = Color.White, fontSize = 14.sp)
                if (!isPermissionGranted) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRequestPermissions) { Text("Grant Location Permission") }
                }
            }
        }
    } else {
        val scrollState = rememberScrollState()
        val backgroundThemeColor = if (isNightMode) Color(0xFF1E293B) else if (currentWeatherCode == 0) Color(0xFF5A8FC2) else Color(0xFF4B6E91)

        Box(modifier = Modifier.fillMaxSize().background(backgroundThemeColor)) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).verticalScroll(scrollState),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(40.dp))
                Text(text = locationName, style = MaterialTheme.typography.headlineLarge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 34.dp.value.sp)
                Spacer(modifier = Modifier.height(24.dp))
                Text(text = "$temperatureText°", style = MaterialTheme.typography.displayLarge, color = Color.White, fontSize = 99.dp.value.sp)
                Text(text = statusText, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(20.dp))

                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0x26FFFFFF))) {
                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Text(text = "🌅 Sunrise: $sunriseTime", color = Color.White)
                        Text(text = "🌇 Sunset: $sunsetTime", color = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    items(12) { index ->
                        val targetHour = (currentHour + index) % 24
                        val temp = if (hourlyForecast.size > targetHour) hourlyForecast[targetHour].toInt() else 20
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF)), modifier = Modifier.width(65.dp)) {
                            Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = "${targetHour}:00", color = Color.White, fontSize = 12.sp)
                                Text(text = "$temp°", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF))) { Text("Wind: $windSpeed", color = Color.White, modifier = Modifier.padding(12.dp)) }
                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = CardDefaults.cardColors().containerColor)) { Text("Humidity: $humidity", color = Color.White, modifier = Modifier.padding(12.dp)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF))) { Text("Feels: $feelsLike", color = Color.White, modifier = Modifier.padding(12.dp)) }
                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF))) { Text("Rain: $rainProbability", color = Color.White, modifier = Modifier.padding(12.dp)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF))) { Text("UV: $uvIndex", color = Color.White, modifier = Modifier.padding(12.dp)) }
                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0x33FFFFFF))) { Text("AQI: $airQualityLabel", color = Color.White, modifier = Modifier.padding(12.dp)) }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0x40FFFFFF))) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("📅 10-Day Forecast Summary", color = Color.White, fontWeight = FontWeight.Bold)
                        for (i in 0 until 10) {
                            val baseIndex = i * 24
                            val temp = if (hourlyForecast.isNotEmpty() && hourlyForecast.size > baseIndex) hourlyForecast[baseIndex].toInt() else 22
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Day $i", color = Color.White)
                                Text("$temp°", color = Color.White)
                                Canvas(modifier = Modifier.width(100.dp).height(4.dp).align(Alignment.CenterVertically)) {
                                    drawRoundRect(color = Color.White.copy(alpha = 0.3f), size = Size(size.width, size.height), cornerRadius = CornerRadius(2f, 2f))
                                    drawRoundRect(color = Color(0xFF62A2E9), topLeft = Offset(size.width * 0.2f, 0f), size = Size(size.width * 0.6f, size.height), cornerRadius = CornerRadius(2f, 2f))
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                if (!isPermissionGranted) {
                    Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) { Text("Grant Location Permission") }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
