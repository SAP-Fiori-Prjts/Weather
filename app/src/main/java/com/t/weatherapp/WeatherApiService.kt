package com.t.weatherapp

import retrofit2.http.GET
import retrofit2.http.Query

interface WeatherApiService {
    @GET("v1/forecast?current_weather=true&hourly=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation_probability,uv_index&daily=weather_code,sunrise,sunset&timezone=auto&forecast_days=10")
    suspend fun getWeather(
        @Query("latitude") lat: Double,
        @Query("longitude") lon: Double
    ): WeatherResponse

    @GET("v1/air-quality?hourly=european_aqi&timezone=auto")
    suspend fun getAirQuality(
        @Query("latitude") lat: Double,
        @Query("longitude") lon: Double
    ): AirQualityResponse
}

data class WeatherResponse(
    val current_weather: CurrentWeather,
    val hourly: HourlyData,
    val daily: DailyData
) {
    val currentWeather: CurrentWeather get() = current_weather
}

data class CurrentWeather(
    val temperature: Double,
    val weathercode: Int,
    val windspeed: Double
) {
    val weatherCode: Int get() = weathercode
    val windSpeed: Int get() = windspeed.toInt()
}

data class HourlyData(
    val temperature_2m: List<Double>,
    val relative_humidity_2m: List<Double>?,
    val apparent_temperature: List<Double>?,
    val precipitation_probability: List<Double>?,
    val uv_index: List<Double>?
) {
    val temperatureList: List<Double> get() = temperature_2m
    val humidityList: List<Double>? get() = relative_humidity_2m
    val feelsLikeList: List<Double>? get() = apparent_temperature
    val rainProbList: List<Double>? get() = precipitation_probability
    val uvIndexList: List<Double>? get() = uv_index
}

data class DailyData(
    val weather_code: List<Int>,
    val sunrise: List<String>?,
    val sunset: List<String>?
) {
    val dailyWeatherCodes: List<Int> get() = weather_code
    val sunriseList: List<String>? get() = sunrise
    val sunsetList: List<String>? get() = sunset
}

data class AirQualityResponse(
    val hourly: AirQualityHourly
)

data class AirQualityHourly(
    val european_aqi: List<Double>?
) {
    val aqiList: List<Double>? get() = european_aqi
}
