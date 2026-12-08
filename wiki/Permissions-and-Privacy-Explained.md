# 🔑 Permissions & Privacy Explained

Hey everyone! As someone building an offline-first app, I want to be 100% transparent with you about every single permission requested in `AndroidManifest.xml`. 

Every permission requested serves one purpose: **letting you make phone calls, manage your contacts, and screen calls safely on your device.**

---

## 📋 What Each Permission Does & Why It Is Needed

| Permission Name | Why Secure Dialer Needs It | How Your Privacy Is Protected |
| :--- | :--- | :--- |
| `READ_PHONE_STATE` / `READ_PHONE_NUMBERS` | Detects active call states, network carrier status, and SIM card slots on dual-SIM phones. | Reads only on-device hardware state; never uploaded. |
| `CALL_PHONE` | Allows you to place phone calls when tapping numbers on the dialpad or speed dial. | Connects directly to your carrier through Android telephony. |
| `READ_CALL_LOG` | Shows your recent incoming, outgoing, and missed calls in the Recents tab. | Processed locally on your phone only. |
| `WRITE_CALL_LOG` | Lets you delete call log entries or clear history. | Updates only your local call logs. |
| `READ_CONTACTS` | Displays your contacts inside the T9 dialpad search and Contacts list. | Reads local address book records without cloud syncing. |
| `WRITE_CONTACTS` | Allows you to add, edit, or delete contacts directly in the app. | Modifies your local contacts directly. |
| `MODIFY_AUDIO_SETTINGS` / `BLUETOOTH_CONNECT` | Routes active voice call audio cleanly between earpiece, speakerphone, and Bluetooth headsets (`BLUETOOTH` / `BLUETOOTH_ADMIN` on API ≤ 30). | Standard audio accessory routing only; no tracking. |
| `USE_BIOMETRIC` | Authenticates user identity before unlocking the app when Biometric App Lock is enabled. | Hardware KeyStore authentication; zero biometric data stored. |
| `USE_FULL_SCREEN_INTENT` / `SYSTEM_ALERT_WINDOW` | Displays full-screen incoming call UI over the lock screen and the optional floating call pill. | Strictly local call UI controls; configurable in settings. |
| `SCHEDULE_EXACT_ALARM` / `RECEIVE_BOOT_COMPLETED` | Triggers scheduled Callback Reminders & Fake Calls on time and reschedules after reboot. | Local `AlarmManager` scheduling only; Direct Boot aware. |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_PHONE_CALL` | Keeps active `InCallService` and simulated voice playback alive under Android 14+. | Prevents OS suspension during active phone calls. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional user prompt to keep incoming call alerts reliable on aggressive OEM ROMs. | Prevents background service suspension on MIUI/OneUI/ColorOS. |
| `POST_NOTIFICATIONS` | Displays active in-call banners, missed call badges, and callback reminders (Android 13+). | Local system notifications only. |
| `WAKE_LOCK` / `VIBRATE` | Controls proximity screen-off during calls and delivers keypad/call haptic feedback. | Purely local device hardware controls. |
| `BIND_INCALL_SERVICE` / `BIND_SCREENING_SERVICE` | System service bindings allowing Android's Default Phone App & Call Screening integration. | Enforced by Android OS exclusively for the user-selected default dialer. |

---

## 🚫 Permissions We Intentionally NEVER Include

To make sure your data can never be compromised or tracked, these permissions are **completely absent** from Secure Dialer:

| Excluded Permission | Why We Never Include It |
| :--- | :--- |
| ❌ **`android.permission.INTERNET`** | **Zero Network Access:** The app has no internet capability. It is physically impossible to leak or upload your call logs, contacts, or data to any server. |
| ❌ **`android.permission.ACCESS_FINE_LOCATION`** | **Zero GPS Tracking:** Your physical location is never requested or accessed. |
| ❌ **`android.permission.READ_EXTERNAL_STORAGE`** | **No File Inspection:** Your private device storage, photos, and files are never touched. |
| ❌ **`android.permission.CAMERA`** | **No Camera Access:** Camera hardware is never activated. |

---

## ⚖️ How Secure Dialer Compares to Other Apps

| Feature | Secure Dialer | Stock Dialers (Google / Samsung) | Cloud Call Blockers (Truecaller) |
| :--- | :---: | :---: | :---: |
| **Internet Access** | ❌ **Completely Blocked** | ✅ Enabled | ✅ Required |
| **Call Log Tracking** | ❌ **Zero Telemetry** | ⚠️ Synced to Cloud / Analytics | ⚠️ Uploaded to Cloud Servers |
| **Address Book Uploads** | ❌ **Zero Uploads** | ⚠️ Synced to OEM / Google Account | ⚠️ Searchable by Others |
| **Spam Screening** | 🛡️ **100% Offline Local DB** | 🌐 Cloud Lookups | 🌐 Cloud Queries |
| **Ads & Monetization** | ❌ **100% Free & No Ads** | ❌ Pre-installed | ⚠️ Ads & Subscriptions |

---

📍 **Quick Links:** [[Home]] | [[Installation and Obtainium Guide]] | [[FAQ and Troubleshooting]] | [[Security and Encryption Architecture]] | [[Wall of Honor]]
