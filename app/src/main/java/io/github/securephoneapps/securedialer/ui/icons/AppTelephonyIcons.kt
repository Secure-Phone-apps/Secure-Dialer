/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * In-Call, Dynamic Island, Call Detail, and Fake Call icons loaded only when call/detail UIs compose.
 */
object AppTelephonyIcons {
    val AccessTime: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "AccessTime",
            "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z",
            "M12.5 7H11v6l5.25 3.15 0.75-1.23-4.5-2.67z"
        )
    }

    val Alarm: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Alarm",
            "M22 5.72l-4.6-3.86-1.29 1.53 4.6 3.86L22 5.72zM7.88 3.39L6.6 1.86 2 5.71l1.29 1.53 4.59-3.85zM12.5 8H11v6l4.75 2.85 0.75-1.23-4-2.37V8zM12 4c-4.97 0-9 4.03-9 9s4.02 9 9 9c4.97 0 9-4.03 9-9s-4.03-9-9-9zM12 20c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z"
        )
    }

    val BarChart: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "BarChart",
            "M4 9h4v11H4zM16 13h4v7h-4zM10 4h4v16h-4z"
        )
    }

    val Bluetooth: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Bluetooth",
            "M17.71 7.71L12 2h-1v7.59L6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 11 14.41V22h1l5.71-5.71-4.3-4.29 4.3-4.29zM13 5.83l1.88 1.88L13 9.59V5.83zM14.88 16.29L13 18.17v-3.76l1.88 1.88z"
        )
    }

    val BluetoothConnected: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "BluetoothConnected",
            "M7 12l-2-2-2 2 2 2 2-2zM17.71 7.71L12 2h-1v7.59L6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 11 14.41V22h1l5.71-5.71-4.3-4.29 4.3-4.29zM13 5.83l1.88 1.88L13 9.59V5.83zM14.88 16.29L13 18.17v-3.76l1.88 1.88zM19 10l-2 2 2 2 2-2-2-2z"
        )
    }

    val BusinessCenter: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "BusinessCenter",
            "M10 16v-1H3.01L3 19c0 1.11 0.89 2 2 2h14c1.11 0 2-0.89 2-2v-4h-7v1h-4zM20 7h-4.01V5l-2-2h-4l-2 2v2H4c-1.1 0-2 0.9-2 2v3c0 1.11 0.89 2 2 2h6v-2h4v2h6c1.1 0 2-0.9 2-2V9c0-1.1-0.9-2-2-2zM14 7h-4V5h4v2z"
        )
    }

    val CalendarToday: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CalendarToday",
            "M20 3h-1V1h-2v2H7V1H5v2H4c-1.1 0-2 0.9-2 2v16c0 1.1 0.9 2 2 2h16c1.1 0 2-0.9 2-2V5c0-1.1-0.9-2-2-2zM20 21H4V8h16v13z"
        )
    }

    val CallEnd: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CallEnd",
            "M12 9c-1.6 0-3.15 0.25-4.6 0.72v3.1c0 0.39-0.23 0.74-0.56 0.9-0.98 0.49-1.87 1.12-2.66 1.85-0.18 0.18-0.43 0.28-0.7 0.28-0.28 0-0.53-0.11-0.71-0.29L0.29 13.08c-0.18-0.17-0.29-0.42-0.29-0.7 0-0.28 0.11-0.53 0.29-0.71C3.34 8.78 7.46 7 12 7s8.66 1.78 11.71 4.67c0.18 0.18 0.29 0.43 0.29 0.71 0 0.28-0.11 0.53-0.29 0.71l-2.48 2.48c-0.18 0.18-0.43 0.29-0.71 0.29-0.27 0-0.52-0.11-0.7-0.28-0.79-0.74-1.69-1.36-2.67-1.85-0.33-0.16-0.56-0.5-0.56-0.9v-3.1C15.15 9.25 13.6 9 12 9z"
        )
    }

    val CallMerge: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CallMerge",
            "M17 20.41L18.41 19 15 15.59 13.59 17 17 20.41zM7.5 8H11v5.59L5.59 19 7 20.41l6-6V8h3.5L12 3.5 7.5 8z",
            autoMirror = true
        )
    }

    val Cancel: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Cancel",
            "M12 2C6.47 2 2 6.47 2 12s4.47 10 10 10 10-4.47 10-10S17.53 2 12 2zM17 15.59L15.59 17 12 13.41 8.41 17 7 15.59 10.59 12 7 8.41 8.41 7 12 10.59 15.59 7 17 8.41 13.41 12 17 15.59z"
        )
    }

    val CellTower: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "CellTower",
            "M7.3 14.7l1.2-1.2c-1-1-1.5-2.3-1.5-3.5 0-1.3 0.5-2.6 1.5-3.5L7.3 5.3C6 6.6 5.3 8.3 5.3 10S6 13.4 7.3 14.7z",
            "M19.1 2.9l-1.2 1.2C19.3 5.5 20.3 7.6 20.3 10c0 2.4-1 4.5-2.4 5.9l1.2 1.2C20.9 15.3 22 12.8 22 10S20.9 4.7 19.1 2.9z",
            "M6.1 4.1L4.9 2.9C3.1 4.7 2 7.2 2 10s1.1 5.3 2.9 7.1l1.2-1.2C4.7 14.5 3.7 12.4 3.7 10S4.7 5.5 6.1 4.1z",
            "M16.7 14.7c1.3-1.3 2-3 2-4.7s-0.7-3.4-2-4.7l-1.2 1.2c1 1 1.5 2.3 1.5 3.5 0 1.3-0.5 2.6-1.5 3.5L16.7 14.7z",
            "M14.5 10c0-1.38-1.12-2.5-2.5-2.5S9.5 8.62 9.5 10c0 0.76 0.34 1.42 0.87 1.88L7 22h2l0.67-2h4.67L15 22h2l-3.37-10.12C14.16 11.42 14.5 10.76 14.5 10zM10.33 18L12 13l1.67 5H10.33z"
        )
    }

    val ContentCopy: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "ContentCopy",
            "M16 1H4c-1.1 0-2 0.9-2 2v14h2V3h12V1zM19 5H8c-1.1 0-2 0.9-2 2v14c0 1.1 0.9 2 2 2h11c1.1 0 2-0.9 2-2V7c0-1.1-0.9-2-2-2zM19 21H8V7h11v14z"
        )
    }

    val EditNote: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "EditNote",
            "M3 10h11v2H3V10zM3 8h11V6H3V8zM3 16h7v-2H3V16zM18.01 12.87l0.71-0.71c0.39-0.39 1.02-0.39 1.41 0l0.71 0.71c0.39 0.39 0.39 1.02 0 1.41l-0.71 0.71L18.01 12.87zM17.3 13.58l-5.3 5.3V21h2.12l5.3-5.3L17.3 13.58z"
        )
    }

    val FlashlightOn: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "FlashlightOn",
            "M6 2h12v3H6zM6 7v1l2 3v11h8V11l2-3V7H6zM12 15.5c-0.83 0-1.5-0.67-1.5-1.5s0.67-1.5 1.5-1.5 1.5 0.67 1.5 1.5-0.67 1.5-1.5 1.5z"
        )
    }

    val GroupAdd: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "GroupAdd",
            "M22 9V7h-2v2h-2v2h2v2h2v-2h2V9zM8 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zM8 14c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4zM12.51 4.05C13.43 5.11 14 6.49 14 8s-0.57 2.89-1.49 3.95C14.47 11.7 16 10.04 16 8s-1.53-3.7-3.49-3.95zM16.53 13.83C17.42 14.66 18 15.7 18 17v3h2v-3c0-1.45-1.59-2.51-3.47-3.17z"
        )
    }

    val Groups: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Groups",
            "M12 12.75c1.63 0 3.07 0.39 4.24 0.9 1.08 0.48 1.76 1.56 1.76 2.73V18H6v-1.61c0-1.18 0.68-2.26 1.76-2.73 1.17-0.52 2.61-0.91 4.24-0.91zM4 13c1.1 0 2-0.9 2-2s-0.9-2-2-2-2 0.9-2 2 0.9 2 2 2zM5.13 14.1C4.76 14.04 4.39 14 4 14c-0.99 0-1.93 0.21-2.78 0.58C0.48 14.9 0 15.62 0 16.43V18h4.5v-1.61c0-0.83 0.23-1.61 0.63-2.29zM20 13c1.1 0 2-0.9 2-2s-0.9-2-2-2-2 0.9-2 2 0.9 2 2 2zM24 16.43c0-0.81-0.48-1.53-1.22-1.85C21.93 14.21 20.99 14 20 14c-0.39 0-0.76 0.04-1.13 0.1 0.4 0.68 0.63 1.46 0.63 2.29V18H24V16.43zM12 6c1.66 0 3 1.34 3 3s-1.34 3-3 3-3-1.34-3-3 1.34-3 3-3z"
        )
    }

    val Headphones: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Headphones",
            "M12 3c-4.97 0-9 4.03-9 9v7c0 1.1 0.9 2 2 2h4v-8H5v-1c0-3.87 3.13-7 7-7s7 3.13 7 7v1h-4v8h4c1.1 0 2-0.9 2-2v-7c0-4.97-4.03-9-9-9z"
        )
    }

    val HourglassBottom: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "HourglassBottom",
            "M18 22l-0.01-6L14 12l3.99-4.01L18 2H6v6l4 4-4 3.99V22H18zM8 7.5V4h8v3.5l-4 4L8 7.5z"
        )
    }

    val Mic: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Mic",
            "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zM17.3 11c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-0.48 6-3.3 6-6.72h-1.7z"
        )
    }

    val MicOff: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "MicOff",
            "M19 11h-1.7c0 0.74-0.16 1.43-0.43 2.05l1.23 1.23c0.56-0.98 0.9-2.09 0.9-3.28zM14.98 11.17c0-0.06 0.02-0.11 0.02-0.17V5c0-1.66-1.34-3-3-3S9 3.34 9 5v0.18l5.98 5.99zM4.27 3L3 4.27l6.01 6.01V11c0 1.66 1.33 3 2.99 3 0.22 0 0.44-0.03 0.65-0.08l1.66 1.66c-0.71 0.33-1.5 0.52-2.31 0.52-2.76 0-5.3-2.1-5.3-5.1H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c0.91-0.13 1.77-0.45 2.54-0.9L19.73 21 21 19.73 4.27 3z"
        )
    }

    val NoteAlt: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "NoteAlt",
            "M19 3h-4.18C14.4 1.84 13.3 1 12 1S9.6 1.84 9.18 3H5C3.9 3 3 3.9 3 5v14c0 1.1 0.9 2 2 2h14c1.1 0 2-0.9 2-2V5C21 3.9 20.1 3 19 3zM12 2.75c0.41 0 0.75 0.34 0.75 0.75S12.41 4.25 12 4.25 11.25 3.91 11.25 3.5 11.59 2.75 12 2.75zM9.1 17H7v-2.14l5.96-5.96 2.12 2.12L9.1 17zM16.85 9.27l-1.06 1.06-2.12-2.12 1.06-1.06c0.2-0.2 0.51-0.2 0.71 0l1.41 1.41C17.05 8.76 17.05 9.07 16.85 9.27z"
        )
    }

    val NotificationAdd: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "NotificationAdd",
            "M10 20h4c0 1.1-0.9 2-2 2S10 21.1 10 20zM14 9c0 2.61 1.67 4.83 4 5.66L18 17h2v2H4v-2h2v-7c0-2.79 1.91-5.14 4.5-5.8V3.5C10.5 2.67 11.17 2 12 2s1.5 0.67 1.5 1.5v0.7c0.71 0.18 1.36 0.49 1.95 0.9C14.54 6.14 14 7.51 14 9zM24 8h-3V5h-2v3h-3v2h3v3h2v-3h3V8z"
        )
    }

    val OpenInFull: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "OpenInFull",
            "M21 11V3h-8l3.29 3.29-10 10L3 13v8h8l-3.29-3.29 10-10z"
        )
    }

    val Pause: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Pause",
            "M6 19h4V5H6v14zM14 5v14h4V5h-4z"
        )
    }

    val PhoneCallback: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhoneCallback",
            "M6.62 10.79c1.44 2.83 3.76 5.14 6.59 6.59l2.2-2.2c0.27-0.27 0.67-0.36 1.02-0.24 1.12 0.37 2.33 0.57 3.57 0.57 0.55 0 1 0.45 1 1V20c0 0.55-0.45 1-1 1-9.39 0-17-7.61-17-17 0-0.55 0.45-1 1-1h3.5c0.55 0 1 0.45 1 1 0 1.25 0.2 2.45 0.57 3.57 0.11 0.35 0.03 0.74-0.25 1.02l-2.2 2.2zM20.16 3.73L13.02 10.87v-2.85H11v6h6v-1.99h-2.55l7.15-7.15z",
            autoMirror = true
        )
    }

    val PhoneForwarded: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhoneForwarded",
            "M18 11l5-5-5-5v3h-4v4h4v3zM20 15.5c-1.25 0-2.45-0.2-3.57-0.57-0.35-0.11-0.74-0.03-1.02 0.24l-2.2 2.2c-2.83-1.44-5.15-3.75-6.59-6.59l2.2-2.21c0.28-0.26 0.36-0.65 0.25-1C8.7 6.45 8.5 5.25 8.5 4c0-0.55-0.45-1-1-1H4c-0.55 0-1 0.45-1 1 0 9.39 7.61 17 17 17 0.55 0 1-0.45 1-1v-3.5c0-0.55-0.45-1-1-1z",
            autoMirror = true
        )
    }

    val PhoneInTalk: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhoneInTalk",
            "M20 15.5c-1.25 0-2.45-0.2-3.57-0.57-0.35-0.11-0.74-0.03-1.02 0.24l-2.2 2.2c-2.83-1.44-5.15-3.75-6.59-6.59l2.2-2.21c0.28-0.26 0.36-0.65 0.25-1C8.7 6.45 8.5 5.25 8.5 4c0-0.55-0.45-1-1-1H4c-0.55 0-1 0.45-1 1 0 9.39 7.61 17 17 17 0.55 0 1-0.45 1-1v-3.5c0-0.55-0.45-1-1-1zM19 12h2c0-4.97-4.03-9-9-9v2c3.87 0 7 3.13 7 7zM15 12h2c0-2.76-2.24-5-5-5v2c1.66 0 3 1.34 3 3z"
        )
    }

    val PhonePaused: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PhonePaused",
            "M17 3h-2v7h2V3zM20 15.5c-1.25 0-2.45-0.2-3.57-0.57-0.35-0.11-0.74-0.03-1.02 0.24l-2.2 2.2c-2.83-1.44-5.15-3.75-6.59-6.59l2.2-2.21c0.28-0.26 0.36-0.65 0.25-1C8.7 6.45 8.5 5.25 8.5 4c0-0.55-0.45-1-1-1H4c-0.55 0-1 0.45-1 1 0 9.39 7.61 17 17 17 0.55 0 1-0.45 1-1v-3.5c0-0.55-0.45-1-1-1zM19 3v7h2V3h-2z"
        )
    }

    val PictureInPicture: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "PictureInPicture",
            "M19 7h-8v6h8V7zM21 3H3c-1.1 0-2 0.9-2 2v14c0 1.1 0.9 1.98 2 1.98h18c1.1 0 2-0.88 2-1.98V5c0-1.1-0.9-2-2-2zM21 19.01H3V4.98h18v14.03z"
        )
    }

    val Schedule: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Schedule",
            "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z",
            "M12.5 7H11v6l5.25 3.15 0.75-1.23-4.5-2.67z"
        )
    }

    val SimCard: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "SimCard",
            "M19.99 4c0-1.1-0.89-2-1.99-2h-8L4 8v12c0 1.1 0.9 2 2 2h12.01c1.1 0 1.99-0.9 1.99-2l-0.01-16zM9 19H7v-2h2v2zM17 19h-2v-2h2v2zM9 15H7v-4h2v4zM13 19h-2v-4h2v4zM13 13h-2v-2h2v2zM17 15h-2v-4h2v4z"
        )
    }

    val Sms: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Sms",
            "M20 2H4c-1.1 0-1.99 0.9-1.99 2L2 22l4-4h14c1.1 0 2-0.9 2-2V4c0-1.1-0.9-2-2-2zM9 11H7V9h2v2zM13 11h-2V9h2v2zM17 11h-2V9h2v2z"
        )
    }

    val Stop: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Stop",
            "M6 6h12v12H6z"
        )
    }

    val Timer: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "Timer",
            "M15 1H9v2h6V1zM11 14h2V8h-2v6zM19.03 7.39l1.42-1.42c-0.43-0.51-0.9-0.99-1.41-1.41l-1.42 1.42C16.07 4.74 14.12 4 12 4c-4.97 0-9 4.03-9 9s4.02 9 9 9 9-4.03 9-9c0-2.12-0.74-4.07-1.97-5.61zM12 20c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z"
        )
    }

    val UnfoldLess: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "UnfoldLess",
            "M7.41 18.59L8.83 20 12 16.83 15.17 20l1.41-1.41L12 14l-4.59 4.59zM16.59 5.41L15.17 4 12 7.17 8.83 4 7.41 5.41 12 10l4.59-4.59z"
        )
    }

    val VolumeDown: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "VolumeDown",
            "M18.5 12c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-0.73 2.5-2.25 2.5-4.02zM5 9v6h4l5 5V4L9 9H5z",
            autoMirror = true
        )
    }

    val VolumeUp: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        buildMaterialIcon(
            "VolumeUp",
            "M3 9v6h4l5 5V4L7 9H3zM16.5 12c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-0.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89 0.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-0.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z",
            autoMirror = true
        )
    }
}
