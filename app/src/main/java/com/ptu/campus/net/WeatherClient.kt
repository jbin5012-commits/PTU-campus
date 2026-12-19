package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 首页天气：Open-Meteo 免密钥公开接口（无鉴权、无请求频率限制），莆田校区坐标。
 * 失败时不影响其它功能，界面走本机缓存。
 */
object WeatherClient {
    /** 莆田学院紫霄校区坐标。 */
    private const val LAT = 25.4540
    private const val LON = 119.0075
    private const val URL =
        "https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=Asia%2FShanghai&forecast_days=3"

    private val http: OkHttpClient = HttpClients.builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .build()

    data class Sample(
        val temp: Double,
        val feelsLike: Double,
        val humidity: Int,
        val windKph: Double,
        val code: Int,
        val isDay: Boolean,
        val high: Double,
        val low: Double,
        val days: List<com.ptu.campus.data.WeatherDay>,
    )

    fun fetch(): WanxiaoClient.Result<Sample> = try {
        val req = Request.Builder().url(URL).header("User-Agent", "PTU-Campus/1.0").get().build()
        http.newCall(req).execute().use { resp ->
            if (resp.code != 200) {
                return WanxiaoClient.Result(false, message = "天气接口 HTTP ${resp.code}")
            }
            val text = resp.body?.string().orEmpty()
            val o = runCatching { JSONObject(text) }.getOrNull()
                ?: return WanxiaoClient.Result(false, message = "天气响应解析失败：${text.take(120)}")
            val cur = o.optJSONObject("current") ?: return WanxiaoClient.Result(false, message = "天气无 current 数据")
            val daily = o.optJSONObject("daily") ?: return WanxiaoClient.Result(false, message = "天气无 daily 数据")
            val time = cur.optString("time", "")
            val isDay = (time.split("T").getOrNull(1) ?: "").isBlank()
            val days = ArrayList<com.ptu.campus.data.WeatherDay>()
            val dt = daily.optJSONArray("time") ?: return WanxiaoClient.Result(false, message = "天气无日期")
            val codeArr = daily.optJSONArray("weather_code") ?: JSONArray()
            val hiArr = daily.optJSONArray("temperature_2m_max") ?: JSONArray()
            val loArr = daily.optJSONArray("temperature_2m_min") ?: JSONArray()
            for (i in 0 until dt.length()) {
                days.add(
                    com.ptu.campus.data.WeatherDay(
                        date = dt.optString(i, ""),
                        code = codeArr.optInt(i, 0),
                        high = hiArr.optDouble(i, 0.0),
                        low = loArr.optDouble(i, 0.0),
                    )
                )
            }
            WanxiaoClient.Result(
                true,
                Sample(
                    temp = cur.optDouble("temperature_2m", 0.0),
                    feelsLike = cur.optDouble("apparent_temperature", cur.optDouble("temperature_2m", 0.0)),
                    humidity = cur.optInt("relative_humidity_2m", 0),
                    windKph = cur.optDouble("wind_speed_10m", 0.0) * 3.6,
                    code = cur.optInt("weather_code", 0),
                    isDay = isDay,
                    high = hiArr.optDouble(0, 0.0),
                    low = loArr.optDouble(0, 0.0),
                    days = days,
                ),
            )
        }
    } catch (e: Exception) {
        WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
    }

    /** WMO 天气码中文描述：晴/云/雨等，按官方枚举表描述。 */
    fun describe(code: Int): String = when (code) {
        0 -> "晴"
        1 -> "大致晴"
        2 -> "局部多云"
        3 -> "阴"
        45, 48 -> "有雾"
        51, 53, 55 -> "毛毛雨"
        56, 57 -> "冻毛毛雨"
        61, 63, 65 -> "小雨"
        66, 67 -> "冻雨"
        71, 73, 75 -> "雪"
        77 -> "米雪"
        80, 81, 82 -> "阵雨"
        85, 86 -> "阵雪"
        95 -> "雷暴"
        96, 99 -> "雷暴伴冰雹"
        else -> "未知"
    }

    /** 天气码 emoji 图标，仅界面展示用。 */
    fun icon(code: Int): String = when (code) {
        0, 1 -> "☀️"
        2 -> "⛅"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 56, 57 -> "🌦️"
        61, 63, 65, 66, 67 -> "🌧️"
        71, 73, 75, 77 -> "❄️"
        80, 81, 82 -> "🌦️"
        85, 86 -> "🌨️"
        95, 96, 99 -> "⛈️"
        else -> "🌤️"
    }
}
