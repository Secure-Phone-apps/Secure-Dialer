/*
 * Copyright (C) 2026 Secure-Phone-apps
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

    protected open val shouldBindVoiceCallVolumeStream: Boolean
        get() = this is InCallActivity || CallManager.hasLiveSystemCall() || CallManager.fakeCallOverlayState.value.isActive

    private var activeLocaleTag: String = ""
    private var activeLayoutDirection: Int = View.LAYOUT_DIRECTION_LTR

    override fun attachBaseContext(newBase: Context) {
        val wrapped = LocaleHelper.applyLocale(newBase)
        super.attachBaseContext(wrapped)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val configLocales = resources.configuration.locales
        val initialLocale = if (!configLocales.isEmpty) {
            configLocales.get(0)
        } else {
            LocaleHelper.getActiveLocale(this)
        }
        activeLocaleTag = initialLocale.toLanguageTag()
        activeLayoutDirection = if (LocaleHelper.isRtlLocale(initialLocale)) {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        updateVolumeControlStream()
        if (!BuildConfig.DEBUG) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
    }

    override fun onStart() {
        super.onStart()
        updateVolumeControlStream()
    }

    override fun onResume() {
        super.onResume()
        updateVolumeControlStream()
        recreateIfLocaleChanged(resources.configuration)
    }

    private fun updateVolumeControlStream() {
        volumeControlStream = if (shouldBindVoiceCallVolumeStream) {
            AudioManager.STREAM_VOICE_CALL
        } else {
            AudioManager.USE_DEFAULT_STREAM_TYPE
        }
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
