package ai.maytark.kinobot

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate

/** Applies the saved theme before any screen is drawn, so there is no white flash. */
class KinoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val light = runCatching { Settings.get(this).lightTheme }.getOrDefault(false)
        AppCompatDelegate.setDefaultNightMode(
            if (light) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        )
    }
}
