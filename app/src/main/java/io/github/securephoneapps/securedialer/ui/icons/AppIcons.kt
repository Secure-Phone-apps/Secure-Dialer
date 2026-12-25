/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal fun buildMaterialIcon(
    name: String,
    vararg paths: String,
    autoMirror: Boolean = false,
    fillType: PathFillType = PathFillType.NonZero
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    autoMirror = autoMirror
).apply {
    for (p in paths) {
        addPath(
            pathData = PathParser().parsePathString(p).toNodes(),
            fill = SolidColor(Color.Black),
            pathFillType = fillType
        )
    }
}.build()

/**
 * Startup, Recents, Contacts, Dialpad, and shared chrome icons extracted from Material Filled
 * so the app does not ship the ~10,000-class `material-icons-extended` artifact.
 */
object AppIcons {
    val AccountCircleOutlined: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "AccountCircleOutlined",
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM7.35 18.5C8.66 17.56 10.26 17 12 17s3.34 0.56 4.65 1.5c-1.31 0.94-2.91 1.5-4.65 1.5s-3.34-0.56-4.65-1.5zM18.14 17.12C16.45 15.8 14.32 15 12 15s-4.45 0.8-6.14 2.12C4.7 15.73 4 13.95 4 12c0-4.42 3.58-8 8-8s8 3.58 8 8c0 1.95-0.7 3.73-1.86 5.12z",
            "M12 6c-1.93 0-3.5 1.57-3.5 3.5S10.07 13 12 13s3.5-1.57 3.5-3.5S13.93 6 12 6zM12 11c-0.83 0-1.5-0.67-1.5-1.5S11.17 8 12 8s1.5 0.67 1.5 1.5S12.83 11 12 11z"
        )
    }

    val Backspace: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Backspace",
            "M22 3H7c-0.69 0-1.23 0.35-1.59 0.88L0 12l5.41 8.11c0.36 0.53 0.9 0.89 1.59 0.89h15c1.1 0 2-0.9 2-2V5c0-1.1-0.9-2-2-2zM19 15.59L17.59 17 14 13.41 10.41 17 9 15.59 12.59 12 9 8.41 10.41 7 14 10.59 17.59 7 19 8.41 15.41 12 19 15.59z",
            autoMirror = true
        )
    }

    val Block: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Block",
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM4 12c0-4.42 3.58-8 8-8 1.85 0 3.55 0.63 4.9 1.69L5.69 16.9C4.63 15.55 4 13.85 4 12zM12 20c-1.85 0-3.55-0.63-4.9-1.69L18.31 7.1C19.37 8.45 20 10.15 20 12c0 4.42-3.58 8-8 8z"
        )
    }

    val CallMade: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CallMade",
            "M9 5v2h6.59L4 18.59 5.41 20 17 8.41V15h2V5z",
            autoMirror = true
        )
    }

    val CallMissed: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CallMissed",
            "M19.59 7L12 14.59 6.41 9H11V7H3v8h2v-4.59l7 7 9-9z",
            autoMirror = true
        )
    }

    val CallReceived: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CallReceived",
            "M20 5.41L18.59 4 7 15.59V9H5v10h10v-2H8.41z",
            autoMirror = true
        )
    }

    val Chat: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Chat",
            "M20 2H4c-1.1 0-1.99 0.9-1.99 2L2 22l4-4h14c1.1 0 2-0.9 2-2V4c0-1.1-0.9-2-2-2zM6 9h12v2H6V9zM14 14H6v-2h8v2zM18 8H6V6h12v2z",
            autoMirror = true
        )
    }

    val Contacts: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Contacts",
            "M20 0H4v2h16V0zM4 24h16v-2H4v2zM20 4H4c-1.1 0-2 0.9-2 2v12c0 1.1 0.9 2 2 2h16c1.1 0 2-0.9 2-2V6c0-1.1-0.9-2-2-2zM12 6.75c1.24 0 2.25 1.01 2.25 2.25s-1.01 2.25-2.25 2.25S9.75 10.24 9.75 9 10.76 6.75 12 6.75zM17 17H7v-1.5c0-1.67 3.33-2.5 5-2.5s5 0.83 5 2.5V17z"
        )
    }

    val Dialpad: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Dialpad",
            "M12 19c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM6 1c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM6 7c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM6 13c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM18 5c1.1 0 2-0.9 2-2s-0.9-2-2-2-2 0.9-2 2 0.9 2 2 2zM12 13c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM18 13c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM18 7c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM12 7c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2zM12 1c-1.1 0-2 0.9-2 2s0.9 2 2 2 2-0.9 2-2-0.9-2-2-2z"
        )
    }

    val History: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "History",
            "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89 0.07 0.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-0.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9zM12 8v5l4.28 2.54 0.72-1.21-3.5-2.08V8H12z"
        )
    }

    val LockPerson: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "LockPerson",
            "M18 11c0.7 0 1.37 0.1 2 0.29V10c0-1.1-0.9-2-2-2h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 0.9-2 2v10c0 1.1 0.9 2 2 2h6.26c-0.79-1.13-1.26-2.51-1.26-4 0-3.87 3.13-7 7-7zM9 6c0-1.66 1.34-3 3-3s3 1.34 3 3v2H9V6z",
            "M18 13c-2.76 0-5 2.24-5 5s2.24 5 5 5 5-2.24 5-5-2.24-5-5-5zM18 15c0.83 0 1.5 0.67 1.5 1.5S18.83 18 18 18s-1.5-0.67-1.5-1.5S17.17 15 18 15zM18 21c-1.03 0-1.94-0.52-2.48-1.32 0.73-0.42 1.57-0.68 2.48-0.68s1.75 0.26 2.48 0.68c-0.54 0.8-1.45 1.32-2.48 1.32z"
        )
    }

    val Message: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Message",
            "M20 2H4c-1.1 0-1.99 0.9-1.99 2L2 22l4-4h14c1.1 0 2-0.9 2-2V4c0-1.1-0.9-2-2-2zM18 14H6v-2h12v2zM18 11H6V9h12v2zM18 8H6V6h12v2z",
            autoMirror = true
        )
    }

    val PersonAdd: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PersonAdd",
            "M15 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zM6 10V7H4v3H1v2h3v3h2v-3h3v-2H6zM15 14c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z"
        )
    }

    val PersonOutline: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PersonOutline",
            "M12 5.9c1.16 0 2.1 0.94 2.1 2.1s-0.94 2.1-2.1 2.1S9.9 9.16 9.9 8s0.94-2.1 2.1-2.1m0 9c2.97 0 6.1 1.46 6.1 2.1v1.1H5.9V17c0-0.64 3.13-2.1 6.1-2.1M12 4C9.79 4 8 5.79 8 8s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zM12 13c-2.67 0-8 1.34-8 4v3h16v-3c0-2.66-5.33-4-8-4z"
        )
    }

    val PhoneDisabled: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhoneDisabled",
            "M14.52 17.35C11.39 19.83 7.36 21 3 21c-0.55 0-1-0.45-1-1v-3.49c0-0.55 0.45-1 1-1 1.24 0 2.45-0.2 3.57-0.57 0.35-0.12 0.75-0.03 1.02 0.24l2.2 2.2c0.81-0.42 1.58-0.9 2.3-1.45L1.39 4.22l1.42-1.41L21.19 21.2l-1.41 1.41-5.26-5.26zM17.34 14.54l-1.43-1.43c0.56-0.73 1.05-1.5 1.47-2.32l-2.2-2.2c-0.28-0.28-0.36-0.67-0.25-1.02 0.37-1.12 0.57-2.32 0.57-3.57 0-0.55 0.45-1 1-1H20c0.55 0 1 0.45 1 1 0 3.98-1.37 7.64-3.66 10.54z"
        )
    }

    val SearchOff: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "SearchOff",
            "M15.5 14h-0.79l-0.28-0.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3c-1.61 0-3.09 0.59-4.23 1.57L6.7 6.01C7.48 5.38 8.45 5 9.5 5 11.99 5 14 7.01 14 9.5c0 1.05-0.38 2.02-1.01 2.8l1.44 1.44H14.5l5 5 1.49-1.49-5.49-5.25z",
            "M1.39 4.22l2.14 2.14C3.19 7.34 3 8.4 3 9.5 3 13.09 5.91 16 9.5 16c1.1 0 2.16-0.19 3.14-0.53l5.14 5.14 1.41-1.41L2.81 2.81 1.39 4.22zM9.5 14C7.01 14 5 11.99 5 9.5c0-0.61 0.12-1.19 0.34-1.72l5.88 5.88C10.69 13.88 10.11 14 9.5 14z"
        )
    }

    val Shield: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Shield",
            "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4z"
        )
    }

    val SortByAlpha: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "SortByAlpha",
            "M14.94 4.66h-4.72l2.36-2.36zM10.25 19.37h4.66l-2.33 2.33zM6.1 6.27L1.6 17.73h1.84l0.92-2.45h5.11l0.92 2.45h1.84L7.74 6.27H6.1zM4.97 13.64l1.94-5.18 1.94 5.18H4.97zM15.73 16.14h6.12v1.59h-8.53v-1.29l5.92-8.56h-5.88v-1.6h8.3v1.26l-5.93 8.6z"
        )
    }

    val StarBorder: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "StarBorder",
            "M22 9.24l-7.19-0.62L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21 12 17.27 18.18 21l-1.63-7.03L22 9.24zM12 15.4l-3.76 2.27 1-4.28-3.32-2.88 4.38-0.38L12 6.1l1.71 4.04 4.38 0.38-3.32 2.88 1 4.28L12 15.4z"
        )
    }

    val VerifiedUser: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "VerifiedUser",
            "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zM10 17l-4-4 1.41-1.41L10 14.17l6.59-6.59L18 9l-8 8z"
        )
    }

    val Voicemail: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Voicemail",
            "M18.5 6C15.46 6 13 8.46 13 11.5c0 1.33 0.47 2.55 1.26 3.5H9.74c0.79-0.95 1.26-2.17 1.26-3.5C11 8.46 8.54 6 5.5 6S0 8.46 0 11.5 2.46 17 5.5 17h13c3.04 0 5.5-2.46 5.5-5.5S21.54 6 18.5 6zM5.5 15C3.57 15 2 13.43 2 11.5S3.57 8 5.5 8 9 9.57 9 11.5 7.43 15 5.5 15zM18.5 15c-1.93 0-3.5-1.57-3.5-3.5S16.57 8 18.5 8s3.5 1.57 3.5 3.5-1.57 3.5-3.5 3.5z"
        )
    }

    val WarningAmber: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "WarningAmber",
            "M12 5.99L19.53 19H4.47L12 5.99M12 2L1 21h22L12 2z",
            "M13 16h-2v2h2v-2z",
            "M13 10h-2v4h2v-4z"
        )
    }
}
