package ai.maytark.kinobot

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.util.Locale

object Device {

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun networkLabel(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "مش عارف"
        val net = cm.activeNetwork ?: return "مفيش نت"
        val caps = cm.getNetworkCapabilities(net) ?: return "مفيش نت"
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return "مفيش نت"
        val kind = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "واي فاي"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "داتا"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "كيبل"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "بلوتوث"
            else -> "شبكة"
        }
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return if (validated) kind else "$kind (من غير إنترنت)"
    }

    fun batteryPercent(context: Context): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        if (bm != null) {
            val p = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (p in 0..100) return p
        }
        val intent = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) level * 100 / scale else -1
    }

    fun isCharging(context: Context): Boolean {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return false
        return bm.isCharging
    }

    fun isScreenOn(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) pm.isInteractive else pm.isScreenOn
    }

    fun isPowerSave(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isPowerSaveMode
    }

    fun timeText(): String {
        val now = java.util.Date()
        val f = java.text.SimpleDateFormat("h:mm a", Locale("ar", "EG"))
        return f.format(now)
    }

    fun dateText(): String {
        val now = java.util.Date()
        val f = java.text.SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar", "EG"))
        return f.format(now)
    }

    fun batteryText(context: Context): String {
        val p = batteryPercent(context)
        val charging = if (isCharging(context)) "وبتشحن" else "ومش بتشحن"
        return if (p >= 0) "البطارية $p% $charging" else "مش قادر أقرا البطارية"
    }

    fun statusText(context: Context): String {
        return "${batteryText(context)} • النت: ${networkLabel(context)} • الساعة ${timeText()} • ${dateText()}"
    }
}
