/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Settings, security, ringtone, backup, and permission icons loaded only when Settings or guides open.
 */
object AppSettingsIcons {
    val AdminPanelSettings: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "AdminPanelSettings",
            "M17 11c0.34 0 0.67 0.04 1 0.09V6.27L10.5 3 3 6.27v4.91c0 4.54 3.2 8.79 7.5 9.82 0.55-0.13 1.08-0.32 1.6-0.55-0.69-0.98-1.1-2.17-1.1-3.45 0-3.31 2.69-6 6-6z",
            "M17 13c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zM17 14.38c0.62 0 1.12 0.51 1.12 1.12s-0.51 1.12-1.12 1.12-1.12-0.51-1.12-1.12 0.5-1.12 1.12-1.12zM17 19.75c-0.93 0-1.74-0.46-2.24-1.17 0.05-0.72 1.51-1.08 2.24-1.08 0.72 0 2.19 0.36 2.24 1.08-0.5 0.71-1.31 1.17-2.24 1.17z"
        )
    }

    val AudioFile: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "AudioFile",
            "M14 2H6c-1.1 0-1.99 0.9-1.99 2L4 20c0 1.1 0.89 2 1.99 2H18c1.1 0 2-0.9 2-2V8l-6-6zM16 13h-3v3.75c0 1.24-1.01 2.25-2.25 2.25S8.5 17.99 8.5 16.75c0-1.24 1.01-2.25 2.25-2.25 0.46 0 0.89 0.14 1.25 0.38V11h4V13zM13 9V3.5L18.5 9H13z"
        )
    }

    val AutoAwesome: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "AutoAwesome",
            "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zM11.5 9.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z"
        )
    }

    val Backup: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Backup",
            "M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM14 13v4h-4v-4H7l5-5 5 5h-3z"
        )
    }

    val BatteryChargingFull: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "BatteryChargingFull",
            "M15.67 4H14V2h-4v2H8.33C7.6 4 7 4.6 7 5.33v15.33C7 21.4 7.6 22 8.33 22h7.33c0.74 0 1.34-0.6 1.34-1.33V5.33C17 4.6 16.4 4 15.67 4zM11 20v-5.5H9L13 7v5.5h2L11 20z"
        )
    }

    val BrightnessAuto: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "BrightnessAuto",
            "M10.85 12.65h2.3L12 9l-1.15 3.65zM20 8.69V4h-4.69L12 0.69 8.69 4H4v4.69L0.69 12 4 15.31V20h4.69L12 23.31 15.31 20H20v-4.69L23.31 12 20 8.69zM14.3 16l-0.7-2h-3.2l-0.7 2H7.8L11 7h2l3.2 9h-1.9z"
        )
    }

    val Brush: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Brush",
            "M7 14c-1.66 0-3 1.34-3 3 0 1.31-1.16 2-2 2 0.92 1.22 2.49 2 4 2 2.21 0 4-1.79 4-4 0-1.66-1.34-3-3-3zM20.71 4.63l-1.34-1.34c-0.39-0.39-1.02-0.39-1.41 0L9 12.25 11.75 15l8.96-8.96c0.39-0.39 0.39-1.02 0-1.41z"
        )
    }

    val ChatBubble: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "ChatBubble",
            "M20 2H4c-1.1 0-2 0.9-2 2v18l4-4h14c1.1 0 2-0.9 2-2V4c0-1.1-0.9-2-2-2z"
        )
    }

    val Checklist: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Checklist",
            "M22 7h-9v2h9V7zM22 15h-9v2h9V15zM5.54 11L2 7.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 11zM5.54 19L2 15.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 19z"
        )
    }

    val CloudDownload: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CloudDownload",
            "M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM17 13l-5 5-5-5h3V9h4v4h3z"
        )
    }

    val Code: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Code",
            "M9.4 16.6L4.8 12l4.6-4.6L8 6l-6 6 6 6 1.4-1.4zM14.6 16.6l4.6-4.6-4.6-4.6L16 6l6 6-6 6-1.4-1.4z"
        )
    }

    val ColorLens: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "ColorLens",
            "M12 3c-4.97 0-9 4.03-9 9s4.03 9 9 9c0.83 0 1.5-0.67 1.5-1.5 0-0.39-0.15-0.74-0.39-1.01-0.23-0.26-0.38-0.61-0.38-0.99 0-0.83 0.67-1.5 1.5-1.5H16c2.76 0 5-2.24 5-5 0-4.42-4.03-8-9-8zM6.5 12c-0.83 0-1.5-0.67-1.5-1.5S5.67 9 6.5 9 8 9.67 8 10.5 7.33 12 6.5 12zM9.5 8C8.67 8 8 7.33 8 6.5S8.67 5 9.5 5s1.5 0.67 1.5 1.5S10.33 8 9.5 8zM14.5 8c-0.83 0-1.5-0.67-1.5-1.5S13.67 5 14.5 5s1.5 0.67 1.5 1.5S15.33 8 14.5 8zM17.5 12c-0.83 0-1.5-0.67-1.5-1.5S16.67 9 17.5 9s1.5 0.67 1.5 1.5-0.67 1.5-1.5 1.5z"
        )
    }

    val ContentPaste: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "ContentPaste",
            "M19 2h-4.18C14.4 0.84 13.3 0 12 0c-1.3 0-2.4 0.84-2.82 2H5c-1.1 0-2 0.9-2 2v16c0 1.1 0.9 2 2 2h14c1.1 0 2-0.9 2-2V4c0-1.1-0.9-2-2-2zM12 2c0.55 0 1 0.45 1 1s-0.45 1-1 1-1-0.45-1-1 0.45-1 1-1zM19 20H5V4h2v3h10V4h2v16z"
        )
    }

    val Contrast: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Contrast",
            "M12 22c5.52 0 10-4.48 10-10S17.52 2 12 2 2 6.48 2 12 6.48 22 12 22zM13 4.07c3.94 0.49 7 3.85 7 7.93s-3.05 7.44-7 7.93V4.07z"
        )
    }

    val CropPortrait: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CropPortrait",
            "M17 3H7c-1.1 0-2 0.9-2 2v14c0 1.1 0.9 2 2 2h10c1.1 0 2-0.9 2-2V5c0-1.1-0.9-2-2-2zM17 19H7V5h10v14z"
        )
    }

    val DarkMode: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "DarkMode",
            "M12 3c-4.97 0-9 4.03-9 9s4.03 9 9 9 9-4.03 9-9c0-0.46-0.04-0.92-0.1-1.36-0.98 1.37-2.58 2.26-4.4 2.26-2.98 0-5.4-2.42-5.4-5.4 0-1.81 0.89-3.42 2.26-4.4C12.92 3.04 12.46 3 12 3z"
        )
    }

    val DeleteSweep: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "DeleteSweep",
            "M15 16h4v2h-4zM15 8h7v2h-7zM15 12h6v2h-6zM3 18c0 1.1 0.9 2 2 2h6c1.1 0 2-0.9 2-2V8H3v10zM14 5h-3l-1-1H6L5 5H2v2h12z"
        )
    }

    val Description: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Description",
            "M14 2H6c-1.1 0-1.99 0.9-1.99 2L4 20c0 1.1 0.89 2 1.99 2H18c1.1 0 2-0.9 2-2V8l-6-6zM16 18H8v-2h8v2zM16 14H8v-2h8v2zM13 9V3.5L18.5 9H13z"
        )
    }

    val Download: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Download",
            "M5 20h14v-2H5v2zM19 9h-4V3H9v6H5l7 7 7-7z"
        )
    }

    val FilterList: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "FilterList",
            "M10 18h4v-2h-4v2zM3 6v2h18V6H3zM6 13h12v-2H6v2z"
        )
    }

    val Fingerprint: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Fingerprint",
            "M17.81 4.47c-0.08 0-0.16-0.02-0.23-0.06C15.66 3.42 14 3 12.01 3c-1.98 0-3.86 0.47-5.57 1.41-0.24 0.13-0.54 0.04-0.68-0.2-0.13-0.24-0.04-0.55 0.2-0.68C7.82 2.52 9.86 2 12.01 2c2.13 0 3.99 0.47 6.03 1.52 0.25 0.13 0.34 0.43 0.21 0.67-0.09 0.18-0.26 0.28-0.44 0.28zM3.5 9.72c-0.1 0-0.2-0.03-0.29-0.09-0.23-0.16-0.28-0.47-0.12-0.7 0.99-1.4 2.25-2.5 3.75-3.27C9.98 4.04 14 4.03 17.15 5.65c1.5 0.77 2.76 1.86 3.75 3.25 0.16 0.22 0.11 0.54-0.12 0.7-0.23 0.16-0.54 0.11-0.7-0.12-0.9-1.26-2.04-2.25-3.39-2.94-2.87-1.47-6.54-1.47-9.4 0.01-1.36 0.7-2.5 1.7-3.4 2.96-0.08 0.14-0.23 0.21-0.39 0.21zM9.75 21.79c-0.13 0-0.26-0.05-0.35-0.15-0.87-0.87-1.34-1.43-2.01-2.64-0.69-1.23-1.05-2.73-1.05-4.34 0-2.97 2.54-5.39 5.66-5.39s5.66 2.42 5.66 5.39c0 0.28-0.22 0.5-0.5 0.5s-0.5-0.22-0.5-0.5c0-2.42-2.09-4.39-4.66-4.39-2.57 0-4.66 1.97-4.66 4.39 0 1.44 0.32 2.77 0.93 3.85 0.64 1.15 1.08 1.64 1.85 2.42 0.19 0.2 0.19 0.51 0 0.71-0.11 0.1-0.24 0.15-0.37 0.15zM16.92 19.94c-1.19 0-2.24-0.3-3.1-0.89-1.49-1.01-2.38-2.65-2.38-4.39 0-0.28 0.22-0.5 0.5-0.5s0.5 0.22 0.5 0.5c0 1.41 0.72 2.74 1.94 3.56 0.71 0.48 1.54 0.71 2.54 0.71 0.24 0 0.64-0.03 1.04-0.1 0.27-0.05 0.53 0.13 0.58 0.41 0.05 0.27-0.13 0.53-0.41 0.58-0.57 0.11-1.07 0.12-1.21 0.12zM14.91 22c-0.04 0-0.09-0.01-0.13-0.02-1.59-0.44-2.63-1.03-3.72-2.1-1.4-1.39-2.17-3.24-2.17-5.22 0-1.62 1.38-2.94 3.08-2.94 1.7 0 3.08 1.32 3.08 2.94 0 1.07 0.93 1.94 2.08 1.94s2.08-0.87 2.08-1.94c0-3.77-3.25-6.83-7.25-6.83-2.84 0-5.44 1.58-6.61 4.03-0.39 0.81-0.59 1.76-0.59 2.8 0 0.78 0.07 2.05 0.67 3.61 0.1 0.26-0.03 0.55-0.29 0.64-0.26 0.1-0.55-0.03-0.64-0.29-0.49-1.31-0.73-2.61-0.73-3.96 0-1.2 0.23-2.29 0.68-3.24 1.33-2.79 4.28-4.6 7.51-4.6 4.55 0 8.25 3.51 8.25 7.83 0 1.62-1.38 2.94-3.08 2.94s-3.08-1.32-3.08-2.94c0-1.07-0.93-1.94-2.08-1.94s-2.08 0.87-2.08 1.94c0 1.71 0.66 3.31 1.87 4.51 0.95 0.94 1.86 1.46 3.27 1.85 0.27 0.07 0.42 0.35 0.35 0.61-0.05 0.23-0.26 0.38-0.47 0.38z"
        )
    }

    val Fullscreen: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Fullscreen",
            "M7 14H5v5h5v-2H7v-3zM5 10h2V7h3V5H5v5zM17 17h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z"
        )
    }

    val Gesture: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Gesture",
            "M4.59 6.89c0.7-0.71 1.4-1.35 1.71-1.22 0.5 0.2 0 1.03-0.3 1.52-0.25 0.42-2.86 3.89-2.86 6.31 0 1.28 0.48 2.34 1.34 2.98 0.75 0.56 1.74 0.73 2.64 0.46 1.07-0.31 1.95-1.4 3.06-2.77 1.21-1.49 2.83-3.44 4.08-3.44 1.63 0 1.65 1.01 1.76 1.79-3.78 0.64-5.38 3.67-5.38 5.37 0 1.7 1.44 3.09 3.21 3.09 1.63 0 4.29-1.33 4.69-6.1H21v-2.5h-2.47c-0.15-1.65-1.09-4.2-4.03-4.2-2.25 0-4.18 1.91-4.94 2.84-0.58 0.73-2.06 2.48-2.29 2.72-0.25 0.3-0.68 0.84-1.11 0.84-0.45 0-0.72-0.83-0.36-1.92 0.35-1.09 1.4-2.86 1.85-3.52 0.78-1.14 1.3-1.92 1.3-3.28C8.95 3.69 7.31 3 6.44 3 5.12 3 3.97 4 3.72 4.25c-0.36 0.36-0.66 0.66-0.88 0.93l1.75 1.71zM13.88 18.55c-0.31 0-0.74-0.26-0.74-0.72 0-0.6 0.73-2.2 2.87-2.76-0.3 2.69-1.43 3.48-2.13 3.48z"
        )
    }

    val Help: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Help",
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM13 19h-2v-2h2v2zM15.07 11.25l-0.9 0.92C13.45 12.9 13 13.5 13 15h-2v-0.5c0-1.1 0.45-2.1 1.17-2.83l1.24-1.26c0.37-0.36 0.59-0.86 0.59-1.41 0-1.1-0.9-2-2-2s-2 0.9-2 2H8c0-2.21 1.79-4 4-4s4 1.79 4 4c0 0.88-0.36 1.68-0.93 2.25z",
            autoMirror = true
        )
    }

    val Language: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Language",
            "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM18.92 8h-2.95c-0.32-1.25-0.78-2.45-1.38-3.56 1.84 0.63 3.37 1.91 4.33 3.56zM12 4.04c0.83 1.2 1.48 2.53 1.91 3.96h-3.82c0.43-1.43 1.08-2.76 1.91-3.96zM4.26 14C4.1 13.36 4 12.69 4 12s0.1-1.36 0.26-2h3.38c-0.08 0.66-0.14 1.32-0.14 2 0 0.68 0.06 1.34 0.14 2H4.26zM5.08 16h2.95c0.32 1.25 0.78 2.45 1.38 3.56-1.84-0.63-3.37-1.9-4.33-3.56zM8.03 8H5.08c0.96-1.66 2.49-2.93 4.33-3.56C8.81 5.55 8.35 6.75 8.03 8zM12 19.96c-0.83-1.2-1.48-2.53-1.91-3.96h3.82c-0.43 1.43-1.08 2.76-1.91 3.96zM14.34 14H9.66c-0.09-0.66-0.16-1.32-0.16-2 0-0.68 0.07-1.35 0.16-2h4.68c0.09 0.65 0.16 1.32 0.16 2 0 0.68-0.07 1.34-0.16 2zM14.59 19.56c0.6-1.11 1.06-2.31 1.38-3.56h2.95c-0.96 1.65-2.49 2.93-4.33 3.56zM16.36 14c0.08-0.66 0.14-1.32 0.14-2 0-0.68-0.06-1.34-0.14-2h3.38c0.16 0.64 0.26 1.31 0.26 2s-0.1 1.36-0.26 2h-3.38z"
        )
    }

    val LibraryMusic: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "LibraryMusic",
            "M20 2H8c-1.1 0-2 0.9-2 2v12c0 1.1 0.9 2 2 2h12c1.1 0 2-0.9 2-2V4c0-1.1-0.9-2-2-2zM18 7h-3v5.5c0 1.38-1.12 2.5-2.5 2.5S10 13.88 10 12.5s1.12-2.5 2.5-2.5c0.57 0 1.08 0.19 1.5 0.51V5h4v2zM4 6H2v14c0 1.1 0.9 2 2 2h14v-2H4V6z"
        )
    }

    val LightMode: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "LightMode",
            "M12 7c-2.76 0-5 2.24-5 5s2.24 5 5 5 5-2.24 5-5-2.24-5-5-5zM2 13h2c0.55 0 1-0.45 1-1s-0.45-1-1-1H2c-0.55 0-1 0.45-1 1s0.45 1 1 1zM20 13h2c0.55 0 1-0.45 1-1s-0.45-1-1-1h-2c-0.55 0-1 0.45-1 1s0.45 1 1 1zM11 2v2c0 0.55 0.45 1 1 1s1-0.45 1-1V2c0-0.55-0.45-1-1-1s-1 0.45-1 1zM11 20v2c0 0.55 0.45 1 1 1s1-0.45 1-1v-2c0-0.55-0.45-1-1-1s-1 0.45-1 1zM5.99 4.58c-0.39-0.39-1.03-0.39-1.41 0-0.39 0.39-0.39 1.03 0 1.41l1.06 1.06c0.39 0.39 1.03 0.39 1.41 0s0.39-1.03 0-1.41L5.99 4.58zM18.36 16.95c-0.39-0.39-1.03-0.39-1.41 0-0.39 0.39-0.39 1.03 0 1.41l1.06 1.06c0.39 0.39 1.03 0.39 1.41 0 0.39-0.39 0.39-1.03 0-1.41l-1.06-1.06zM19.42 5.99c0.39-0.39 0.39-1.03 0-1.41-0.39-0.39-1.03-0.39-1.41 0l-1.06 1.06c-0.39 0.39-0.39 1.03 0 1.41s1.03 0.39 1.41 0l1.06-1.06zM7.05 18.36c0.39-0.39 0.39-1.03 0-1.41-0.39-0.39-1.03-0.39-1.41 0l-1.06 1.06c-0.39 0.39-0.39 1.03 0 1.41s1.03 0.39 1.41 0l1.06-1.06z"
        )
    }

    val LockOpen: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "LockOpen",
            "M12 17c1.1 0 2-0.9 2-2s-0.9-2-2-2-2 0.9-2 2 0.9 2 2 2zM18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6h1.9c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2H6c-1.1 0-2 0.9-2 2v10c0 1.1 0.9 2 2 2h12c1.1 0 2-0.9 2-2V10c0-1.1-0.9-2-2-2zM18 20H6V10h12v10z"
        )
    }

    val MusicNote: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "MusicNote",
            "M12 3v10.55c-0.59-0.34-1.27-0.55-2-0.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z"
        )
    }

    val NotificationsActive: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "NotificationsActive",
            "M7.58 4.08L6.15 2.65C3.75 4.48 2.17 7.3 2.03 10.5h2c0.15-2.65 1.51-4.97 3.55-6.42zM19.97 10.5h2c-0.15-3.2-1.73-6.02-4.12-7.85l-1.42 1.43c2.02 1.45 3.39 3.77 3.54 6.42zM18 11c0-3.07-1.64-5.64-4.5-6.32V4c0-0.83-0.67-1.5-1.5-1.5s-1.5 0.67-1.5 1.5v0.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2v-5zM12 22c0.14 0 0.27-0.01 0.4-0.04 0.65-0.14 1.18-0.58 1.44-1.18 0.1-0.24 0.15-0.5 0.15-0.78h-4c0.01 1.1 0.9 2 2.01 2z"
        )
    }

    val NotificationsOff: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "NotificationsOff",
            "M20 18.69L7.84 6.14 5.27 3.49 4 4.76l2.8 2.8v0.01c-0.52 0.99-0.8 2.16-0.8 3.42v5l-2 2v1h13.73l2 2L21 19.72l-1-1.03zM12 22c1.11 0 2-0.89 2-2h-4c0 1.11 0.89 2 2 2zM18 14.68V11c0-3.08-1.64-5.64-4.5-6.32V4c0-0.83-0.67-1.5-1.5-1.5s-1.5 0.67-1.5 1.5v0.68c-0.15 0.03-0.29 0.08-0.42 0.12-0.1 0.03-0.2 0.07-0.3 0.11h-0.01c-0.01 0-0.01 0-0.02 0.01-0.23 0.09-0.46 0.2-0.68 0.31 0 0-0.01 0-0.01 0.01L18 14.68z"
        )
    }

    val NotificationsPaused: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "NotificationsPaused",
            "M12 22c1.1 0 2-0.9 2-2h-4c0 1.1 0.89 2 2 2zM18 16v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-0.83-0.67-1.5-1.5-1.5s-1.5 0.67-1.5 1.5v0.68C7.63 5.36 6 7.93 6 11v5l-2 2v1h16v-1l-2-2zM14.5 9.8l-2.8 3.4h2.8V15h-5v-1.8l2.8-3.4H9.5V8h5v1.8z"
        )
    }

    val OpenInNew: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "OpenInNew",
            "M19 19H5V5h7V3H5c-1.11 0-2 0.9-2 2v14c0 1.1 0.89 2 2 2h14c1.1 0 2-0.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z",
            autoMirror = true
        )
    }

    val Palette: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Palette",
            "M12 3c-4.97 0-9 4.03-9 9s4.03 9 9 9c0.83 0 1.5-0.67 1.5-1.5 0-0.39-0.15-0.74-0.39-1.01-0.23-0.26-0.38-0.61-0.38-0.99 0-0.83 0.67-1.5 1.5-1.5H16c2.76 0 5-2.24 5-5 0-4.42-4.03-8-9-8zM6.5 12c-0.83 0-1.5-0.67-1.5-1.5S5.67 9 6.5 9 8 9.67 8 10.5 7.33 12 6.5 12zM9.5 8C8.67 8 8 7.33 8 6.5S8.67 5 9.5 5s1.5 0.67 1.5 1.5S10.33 8 9.5 8zM14.5 8c-0.83 0-1.5-0.67-1.5-1.5S13.67 5 14.5 5s1.5 0.67 1.5 1.5S15.33 8 14.5 8zM17.5 12c-0.83 0-1.5-0.67-1.5-1.5S16.67 9 17.5 9s1.5 0.67 1.5 1.5-0.67 1.5-1.5 1.5z"
        )
    }

    val PhoneAndroid: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhoneAndroid",
            "M16 1H8C6.34 1 5 2.34 5 4v16c0 1.66 1.34 3 3 3h8c1.66 0 3-1.34 3-3V4c0-1.66-1.34-3-3-3zM14 21h-4v-1h4v1zM17.25 18H6.75V4h10.5v14z"
        )
    }

    val PhonelinkErase: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhonelinkErase",
            "M13 8.2l-1-1-4 4-4-4-1 1 4 4-4 4 1 1 4-4 4 4 1-1-4-4 4-4zM19 1H9c-1.1 0-2 0.9-2 2v3h2V4h10v16H9v-2H7v3c0 1.1 0.9 2 2 2h10c1.1 0 2-0.9 2-2V3c0-1.1-0.9-2-2-2z"
        )
    }

    val PhonelinkLock: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhonelinkLock",
            "M19 1H9c-1.1 0-2 0.9-2 2v3h2V4h10v16H9v-2H7v3c0 1.1 0.9 2 2 2h10c1.1 0 2-0.9 2-2V3c0-1.1-0.9-2-2-2zM10.8 11V9.5C10.8 8.1 9.4 7 8 7S5.2 8.1 5.2 9.5V11c-0.6 0-1.2 0.6-1.2 1.2v3.5c0 0.7 0.6 1.3 1.2 1.3h5.5c0.7 0 1.3-0.6 1.3-1.2v-3.5c0-0.7-0.6-1.3-1.2-1.3zM9.5 11h-3V9.5c0-0.8 0.7-1.3 1.5-1.3s1.5 0.5 1.5 1.3V11z"
        )
    }

    val Pin: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Pin",
            "M20 4H4c-1.1 0-2 0.9-2 2v12c0 1.1 0.9 2 2 2h16c1.1 0 2-0.9 2-2V6c0-1.1-0.9-2-2-2zM7.64 15H6.49v-4.5c-0.55 0.39-1.08 0.71-1.39 0.85v-1.07C5.93 9.93 6.53 9.47 6.82 9h0.83v6zM13.5 13.79c0 0.3-0.11 0.63-0.4 0.88-0.31 0.25-0.76 0.33-1.17 0.33-0.41 0-0.78-0.08-1.06-0.25-0.4-0.23-0.68-0.6-0.8-1.09l0.99-0.4c0.14 0.45 0.43 0.75 0.88 0.75 0.34 0 0.63-0.18 0.63-0.47 0-0.45-0.49-0.52-1.12-0.52v-0.84c0.49 0 0.98-0.08 0.98-0.44 0-0.32-0.28-0.44-0.58-0.44-0.38 0-0.59 0.21-0.74 0.56l-0.96-0.4c0.26-0.57 0.86-1.1 1.72-1.1 0.58 0 0.97 0.16 1.24 0.4 0.27 0.24 0.42 0.58 0.42 0.95 0 0.48-0.28 0.91-0.71 1.07 0.47 0.19 0.71 0.56 0.71 1.11zM18.96 14.37c-0.33 0.42-0.8 0.63-1.36 0.63-0.49 0-0.87-0.15-1.18-0.46-0.35-0.35-0.53-0.86-0.53-1.5v-2.08c0-0.64 0.18-1.14 0.53-1.5 0.31-0.31 0.69-0.46 1.18-0.46 0.55 0 1.03 0.21 1.36 0.63 0.24 0.3 0.39 0.74 0.42 1.26h-1.15c-0.04-0.28-0.12-0.5-0.24-0.66-0.11-0.15-0.26-0.23-0.44-0.23-0.22 0-0.38 0.08-0.49 0.24-0.11 0.16-0.17 0.4-0.17 0.72v2.08c0 0.32 0.06 0.56 0.17 0.72 0.11 0.16 0.27 0.24 0.49 0.24 0.18 0 0.33-0.08 0.44-0.23 0.12-0.16 0.2-0.38 0.24-0.66h1.15c-0.03 0.52-0.18 0.96-0.42 1.26z"
        )
    }

    val PrivacyTip: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PrivacyTip",
            "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zM11 7h2v2h-2V7zM11 11h2v6h-2v-6z"
        )
    }

    val Quickreply: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Quickreply",
            "M22 4c0-1.1-0.9-2-2-2H4c-1.1 0-1.99 0.9-1.99 2L2 22l4-4h9v-8h7V4z",
            "M22.5 16h-2.2l1.7-4h-5v6h2v5z"
        )
    }

    val Restore: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Restore",
            "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89 0.07 0.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-0.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9zM12 8v5l4.28 2.54 0.72-1.21-3.5-2.08V8H12z"
        )
    }

    val ScreenLockPortrait: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "ScreenLockPortrait",
            "M10 16h4c0.55 0 1-0.45 1-1v-3c0-0.55-0.45-1-1-1v-1c0-1.11-0.9-2-2-2-1.11 0-2 0.9-2 2v1c-0.55 0-1 0.45-1 1v3c0 0.55 0.45 1 1 1zM10.8 10c0-0.66 0.54-1.2 1.2-1.2 0.66 0 1.2 0.54 1.2 1.2v1h-2.4v-1zM17 1H7c-1.1 0-2 0.9-2 2v18c0 1.1 0.9 2 2 2h10c1.1 0 2-0.9 2-2V3c0-1.1-0.9-2-2-2zM17 19H7V5h10v14z"
        )
    }

    val ScreenRotation: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "ScreenRotation",
            "M16.48 2.52c3.27 1.55 5.61 4.72 5.97 8.48h1.5C23.44 4.84 18.29 0 12 0l-0.66 0.03 3.81 3.81 1.33-1.32zM10.23 1.75c-0.59-0.59-1.54-0.59-2.12 0L1.75 8.11c-0.59 0.59-0.59 1.54 0 2.12l12.02 12.02c0.59 0.59 1.54 0.59 2.12 0l6.36-6.36c0.59-0.59 0.59-1.54 0-2.12L10.23 1.75zM14.83 21.19L2.81 9.17l6.36-6.36 12.02 12.02-6.36 6.36zM7.52 21.48C4.25 19.94 1.91 16.76 1.55 13H0.05C0.56 19.16 5.71 24 12 24l0.66-0.03-3.81-3.81-1.33 1.32z"
        )
    }

    val Security: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Security",
            "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zM12 11.99h7c-0.53 4.12-3.28 7.79-7 8.94V12H5V6.3l7-3.11v8.8z"
        )
    }

    val SettingsBackupRestore: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "SettingsBackupRestore",
            "M14 12c0-1.1-0.9-2-2-2s-2 0.9-2 2 0.9 2 2 2 2-0.9 2-2zM12 3c-4.97 0-9 4.03-9 9H0l4 4 4-4H5c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.51 0-2.91-0.49-4.06-1.3l-1.42 1.44C8.04 20.3 9.94 21 12 21c4.97 0 9-4.03 9-9s-4.03-9-9-9z"
        )
    }

    val SettingsPhone: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "SettingsPhone",
            "M13 9h-2v2h2V9zM17 9h-2v2h2V9zM20 15.5c-1.25 0-2.45-0.2-3.57-0.57-0.35-0.11-0.74-0.03-1.02 0.24l-2.2 2.2c-2.83-1.44-5.15-3.75-6.59-6.59l2.2-2.21c0.28-0.26 0.36-0.65 0.25-1C8.7 6.45 8.5 5.25 8.5 4c0-0.55-0.45-1-1-1H4c-0.55 0-1 0.45-1 1 0 9.39 7.61 17 17 17 0.55 0 1-0.45 1-1v-3.5c0-0.55-0.45-1-1-1zM19 9v2h2V9h-2z"
        )
    }

    val Speed: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Speed",
            "M20.38 8.57l-1.23 1.85a8 8 0 0 1-0.22 7.58H5.07A8 8 0 0 1 15.58 6.85l1.85-1.23A10 10 0 0 0 3.35 19a2 2 0 0 0 1.72 1h13.85a2 2 0 0 0 1.74-1 10 10 0 0 0-0.27-10.44z",
            "M10.59 15.41a2 2 0 0 0 2.83 0l5.66-8.49-8.49 5.66a2 2 0 0 0 0 2.83z"
        )
    }

    val Style: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Style",
            "M2.53 19.65l1.34 0.56v-9.03l-2.43 5.86c-0.41 1.02 0.08 2.19 1.09 2.61zM22.03 15.95L17.07 3.98c-0.31-0.75-1.04-1.21-1.81-1.23-0.26 0-0.53 0.04-0.79 0.15L7.1 5.95c-0.75 0.31-1.21 1.03-1.23 1.8-0.01 0.27 0.04 0.54 0.15 0.8l4.96 11.97c0.31 0.76 1.05 1.22 1.83 1.23 0.26 0 0.52-0.05 0.77-0.15l7.36-3.05c1.02-0.42 1.51-1.59 1.09-2.6zM7.88 8.75c-0.55 0-1-0.45-1-1s0.45-1 1-1 1 0.45 1 1-0.45 1-1 1zM5.88 19.75c0 1.1 0.9 2 2 2h1.45l-3.45-8.34v6.34z"
        )
    }

    val TouchApp: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "TouchApp",
            "M9 11.24V7.5C9 6.12 10.12 5 11.5 5S14 6.12 14 7.5v3.74c1.21-0.81 2-2.18 2-3.74C16 5.01 13.99 3 11.5 3S7 5.01 7 7.5c0 1.56 0.79 2.93 2 3.74zM18.84 15.87l-4.54-2.26c-0.17-0.07-0.35-0.11-0.54-0.11H13v-6C13 6.67 12.33 6 11.5 6S10 6.67 10 7.5v10.74l-3.43-0.72c-0.08-0.01-0.15-0.03-0.24-0.03-0.31 0-0.59 0.13-0.79 0.33l-0.79 0.8 4.94 4.94c0.27 0.27 0.65 0.44 1.06 0.44h6.79c0.75 0 1.33-0.55 1.44-1.28l0.75-5.27c0.01-0.07 0.02-0.14 0.02-0.2 0-0.62-0.38-1.16-0.91-1.38z"
        )
    }

    val Upload: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Upload",
            "M5 20h14v-2H5v2zM5 10h4v6h6v-6h4l-7-7-7 7z"
        )
    }

    val UploadFile: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "UploadFile",
            "M14 2H6c-1.1 0-1.99 0.9-1.99 2L4 20c0 1.1 0.89 2 1.99 2H18c1.1 0 2-0.9 2-2V8l-6-6zM18 20H6V4h7v5h5v11zM8 15.01l1.41 1.41L11 14.84V19h2v-4.16l1.59 1.59L16 15.01 12.01 11 8 15.01z"
        )
    }

    val Vibration: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Vibration",
            "M0 15h2V9H0v6zM3 17h2V7H3v10zM22 9v6h2V9h-2zM19 17h2V7h-2v10zM16.5 3h-9C6.67 3 6 3.67 6 4.5v15c0 0.83 0.67 1.5 1.5 1.5h9c0.83 0 1.5-0.67 1.5-1.5v-15c0-0.83-0.67-1.5-1.5-1.5zM16 19H8V5h8v14z"
        )
    }

    val Visibility: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Visibility",
            "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zM12 9c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z"
        )
    }

    val VisibilityOff: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "VisibilityOff",
            "M12 7c2.76 0 5 2.24 5 5 0 0.65-0.13 1.26-0.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74 0.25-3.98 0.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28 0.46 0.46C3.08 8.3 1.78 10.02 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-0.3 4.38-0.84l0.42 0.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-0.05 0.21-0.08 0.43-0.08 0.65 0 1.66 1.34 3 3 3 0.22 0 0.44-0.03 0.65-0.08l1.55 1.55c-0.67 0.33-1.41 0.53-2.2 0.53-2.76 0-5-2.24-5-5 0-0.79 0.2-1.53 0.53-2.2zM11.84 9.02l3.15 3.15 0.02-0.16c0-1.66-1.34-3-3-3l-0.17 0.01z"
        )
    }
}
