/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.model

import androidx.annotation.StringRes

sealed interface UiEffect {
    data class ShowToast(val message: String, val durationLong: Boolean = false) : UiEffect
    data class ShowToastRes(
        @param:StringRes val resId: Int,
        val durationLong: Boolean = false,
        val formatArgs: List<Any> = emptyList()
    ) : UiEffect
}
