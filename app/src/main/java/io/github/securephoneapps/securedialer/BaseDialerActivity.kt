/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import io.github.securephoneapps.securedialer.util.LocaleHelper

abstract class BaseDialerActivity : ComponentActivity() {

    private var activeLocaleTag: String = ""
    private var activeLayoutDirection: Int = View.LAYOUT_DIRECTION_LTR

    override fun attachBaseContext(newBase: Context) {
        val wrapped = LocaleHelper.applyLocale(newBase)
        super.attachBaseContext(wrapped)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialLocale = LocaleHelper.getActiveLocale(this)
        activeLocaleTag = initialLocale.toLanguageTag()
        activeLayoutDirection = if (LocaleHelper.isRtlLocale(initialLocale)) {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        if (!BuildConfig.DEBUG) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
    }

    override fun onStart() {
        super.onStart()
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
    }

    override fun onResume() {
        super.onResume()
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        recreateIfLocaleChanged(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        recreateIfLocaleChanged(newConfig)
    }

    private fun recreateIfLocaleChanged(config: Configuration) {
        val targetLocale = LocaleHelper.resolveEffectiveLocale(this, config)
        val newTag = targetLocale.toLanguageTag()
        val newDirection = if (LocaleHelper.isRtlLocale(targetLocale)) {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        if (!newTag.equals(activeLocaleTag, ignoreCase = true) || newDirection != activeLayoutDirection) {
            activeLocaleTag = newTag
            activeLayoutDirection = newDirection
            if (!isFinishing && !isDestroyed) {
                recreate()
            }
        }
    }
}
