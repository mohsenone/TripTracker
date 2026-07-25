package com.peaks.tracker.ui.i18n

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.StringRes
import com.peaks.tracker.data.util.AppLanguage
import com.peaks.tracker.data.util.LocaleHelper

/**
 * App-wide string resolver that respects the locale applied via [LocaleHelper].
 *
 * IMPORTANT: Do **not** store [Context.getApplicationContext] — that drops any
 * [Context.createConfigurationContext] locale and freezes strings on the system
 * language (often Persian). Keep the configuration-wrapped context instead.
 */
object AppStrings {
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var localeContext: Context? = null

    fun init(context: Context) {
        // Prefer the given context as-is (Activity / ConfigurationContext).
        // Only fall back to applicationContext if nothing better is available.
        localeContext = context
    }

    /** Call after language pref changes (before Activity.recreate). */
    fun setLanguage(base: Context, language: AppLanguage) {
        localeContext = LocaleHelper.apply(base.applicationContext, language)
    }

    fun get(@StringRes id: Int): String {
        val ctx = localeContext
            ?: error("AppStrings.init() must be called from Application/Activity")
        return ctx.getString(id)
    }

    fun get(@StringRes id: Int, vararg args: Any): String {
        val ctx = localeContext
            ?: error("AppStrings.init() must be called from Application/Activity")
        return ctx.getString(id, *args)
    }
}
