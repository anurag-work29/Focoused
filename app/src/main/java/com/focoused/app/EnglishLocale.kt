package com.focoused.app

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

internal object EnglishLocale {
    private val locales = LocaleList(Locale.US)
    val requestHeaders = mapOf("Accept-Language" to "en-US,en;q=0.9")

    fun wrap(context: Context): Context {
        val configuration = context.resources.configuration
        if (configuration.locales == locales) return context
        return context.createConfigurationContext(Configuration(configuration).apply { setLocales(locales) })
    }

    fun applyProcessPreference(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java)
            if (manager.applicationLocales != locales) manager.applicationLocales = locales
        }
        ensureProcessDefault()
    }

    fun ensureProcessDefault() {
        if (LocaleList.getDefault() != locales) LocaleList.setDefault(locales)
    }
}

class FocousedApplication : Application() {
    override fun attachBaseContext(base: Context) {
        EnglishLocale.ensureProcessDefault()
        super.attachBaseContext(EnglishLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        EnglishLocale.applyProcessPreference(this)
    }
}
