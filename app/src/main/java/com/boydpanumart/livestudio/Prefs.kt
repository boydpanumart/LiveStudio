package com.boydpanumart.livestudio

import android.content.Context

enum class Platform { YOUTUBE, FACEBOOK, CUSTOM, RECORD }

/** เก็บค่าตั้งค่าทั้งหมดของแอปไว้ในเครื่อง */
class Prefs(context: Context) {
  private val sp = context.getSharedPreferences("livestudio", Context.MODE_PRIVATE)

  var platform: Platform
    get() = runCatching { Platform.valueOf(sp.getString("platform", "YOUTUBE")!!) }.getOrDefault(Platform.YOUTUBE)
    set(v) = sp.edit().putString("platform", v.name).apply()

  fun keyFor(p: Platform): String = sp.getString("key_" + p.name, "") ?: ""
  fun setKey(p: Platform, key: String) = sp.edit().putString("key_" + p.name, key.trim()).apply()

  var customServer: String
    get() = sp.getString("custom_server", "") ?: ""
    set(v) = sp.edit().putString("custom_server", v.trim()).apply()

  var is1080: Boolean
    get() = sp.getBoolean("is1080", true)
    set(v) = sp.edit().putBoolean("is1080", v).apply()

  var portrait: Boolean
    get() = sp.getBoolean("portrait", false)
    set(v) = sp.edit().putBoolean("portrait", v).apply()

  var recordWhileLive: Boolean
    get() = sp.getBoolean("record_while_live", true)
    set(v) = sp.edit().putBoolean("record_while_live", v).apply()

  var bannerText: String
    get() = sp.getString("banner_text", "") ?: ""
    set(v) = sp.edit().putString("banner_text", v).apply()

  var bannerOn: Boolean
    get() = sp.getBoolean("banner_on", false)
    set(v) = sp.edit().putBoolean("banner_on", v).apply()

  var logoOn: Boolean
    get() = sp.getBoolean("logo_on", false)
    set(v) = sp.edit().putBoolean("logo_on", v).apply()

  /** สร้างที่อยู่สำหรับส่งสัญญาณไลฟ์ คืนค่า null ถ้ายังกรอกไม่ครบ */
  fun buildUrl(): String? {
    val key = keyFor(platform).trim()
    return when (platform) {
      Platform.YOUTUBE -> if (key.isEmpty()) null else "rtmp://a.rtmp.youtube.com/live2/$key"
      Platform.FACEBOOK -> if (key.isEmpty()) null else "rtmps://live-api-s.facebook.com:443/rtmp/$key"
      Platform.CUSTOM -> {
        val server = customServer.trim().trimEnd('/')
        when {
          server.isEmpty() -> null
          key.isEmpty() -> server
          else -> "$server/$key"
        }
      }
      Platform.RECORD -> null
    }
  }
}
