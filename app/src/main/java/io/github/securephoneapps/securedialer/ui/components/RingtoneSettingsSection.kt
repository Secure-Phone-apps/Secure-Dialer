/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.RingtoneResolver
import io.github.securephoneapps.securedialer.util.SimAccountInfo
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val RINGTONE_SECTION_TAG = "RingtoneSettings"

@Composable
fun RingtoneSettingsSection(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val sim1Uri by viewModel.sim1RingtoneUri
    val sim2Uri by viewModel.sim2RingtoneUri
    val sim1Title by viewModel.sim1RingtoneTitle
    val sim2Title by viewModel.sim2RingtoneTitle

    var activeSims by remember { mutableStateOf(MultiSimManager.getActiveSimAccounts(context)) }
    var physicalSimCount by remember { mutableIntStateOf(MultiSimManager.getPhysicalSimCount(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                activeSims = MultiSimManager.getActiveSimAccounts(context)
                physicalSimCount = MultiSimManager.getPhysicalSimCount(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isDualSim = activeSims.size >= 2 || physicalSimCount >= 2 || sim2Uri.isNotBlank()

    val sim1Info = activeSims.find { it.slotIndex == 0 } ?: activeSims.getOrNull(0)
    val sim2Info = activeSims.find { it.slotIndex == 1 } ?: activeSims.getOrNull(1)

    val sim1RowTitle = buildSlotRingtoneTitle(
        isDualSim = isDualSim,
        slot = 1,
        simInfo = sim1Info,
        customSimLabels = viewModel.customSimLabels
    )
    val sim2RowTitle = buildSlotRingtoneTitle(
        isDualSim = true,
        slot = 2,
        simInfo = sim2Info,
        customSimLabels = viewModel.customSimLabels
    )

    var sim1DisplaySubtitle by remember {
        mutableStateOf(
            RingtoneResolver.getFastDisplayTitleForSlot(
                context = context,
                configuredValue = sim1Uri,
                cachedTitle = sim1Title
            )
        )
    }
    var sim2DisplaySubtitle by remember {
        mutableStateOf(
            RingtoneResolver.getFastDisplayTitleForSlot(
                context = context,
                configuredValue = sim2Uri,
                cachedTitle = sim2Title
            )
        )
    }

    LaunchedEffect(sim1Uri, sim1Title, sim1Info) {
        sim1DisplaySubtitle = withContext(Dispatchers.IO) {
            RingtoneResolver.getDisplayTitleForSlot(
                context = context,
                simSlot = 1,
                configuredValue = sim1Uri,
                cachedTitle = sim1Title,
                subscriptionId = sim1Info?.subscriptionId
            )
        }
    }

    LaunchedEffect(sim2Uri, sim2Title, sim2Info) {
        sim2DisplaySubtitle = withContext(Dispatchers.IO) {
            RingtoneResolver.getDisplayTitleForSlot(
                context = context,
                simSlot = 2,
                configuredValue = sim2Uri,
                cachedTitle = sim2Title,
                subscriptionId = sim2Info?.subscriptionId
            )
        }
    }

    var dialogSlot by remember { mutableStateOf<Int?>(null) }
    var fallbackListSlot by remember { mutableStateOf<Int?>(null) }
    var pendingPickerSlot by remember { mutableIntStateOf(1) }

    val systemPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pickedUri = result.data?.let { data ->
                IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            if (pickedUri == Settings.System.DEFAULT_RINGTONE_URI) {
                viewModel.clearSimRingtoneToSystemDefault(pendingPickerSlot)
            } else {
                viewModel.setSimSystemRingtoneUri(pendingPickerSlot, pickedUri)
            }
        }
    }

    val audioFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomRingtoneForSim(pendingPickerSlot, uri) { success ->
                Toast.makeText(
                    context,
                    context.getString(
                        if (success) R.string.ringtone_custom_import_success else R.string.ringtone_custom_import_failed
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    HighlightableCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("ringtones_card"),
        cardBgColor = cardBgColor,
        isHighlighted = isMatchTitle(stringResource(R.string.search_item_ringtones), highlightedTitle) ||
            isMatchTitle(sim1RowTitle, highlightedTitle) ||
            isMatchTitle(sim2RowTitle, highlightedTitle) ||
            isMatchTitle(stringResource(R.string.settings_phone_ringtone), highlightedTitle) ||
            isMatchTitle(stringResource(R.string.settings_sim_ringtones_nav), highlightedTitle),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RingtoneSlotRow(
                slot = 1,
                title = sim1RowTitle,
                subtitle = sim1DisplaySubtitle,
                isSilent = sim1Uri == RingtoneResolver.RINGTONE_SILENT_SENTINEL,
                hasCustomOverride = sim1Uri.isNotBlank(),
                onClick = { dialogSlot = 1 },
                onReset = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    viewModel.clearSimRingtoneToSystemDefault(1)
                }
            )

            if (isDualSim) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )
                RingtoneSlotRow(
                    slot = 2,
                    title = sim2RowTitle,
                    subtitle = sim2DisplaySubtitle,
                    isSilent = sim2Uri == RingtoneResolver.RINGTONE_SILENT_SENTINEL,
                    hasCustomOverride = sim2Uri.isNotBlank(),
                    onClick = { dialogSlot = 2 },
                    onReset = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.clearSimRingtoneToSystemDefault(2)
                    }
                )
            }
        }
    }

    dialogSlot?.let { slot ->
        val slotTitle = if (slot == 2) sim2RowTitle else sim1RowTitle
        val slotSubId = if (slot == 2) sim2Info?.subscriptionId else sim1Info?.subscriptionId
        val slotConfiguredUri = if (slot == 2) sim2Uri else sim1Uri
        var systemSlotName by remember(slot, slotSubId) { mutableStateOf("") }
        var systemSlotUri by remember(slot, slotSubId) { mutableStateOf<Uri?>(null) }

        LaunchedEffect(slot, slotSubId) {
            val (resolvedUri, resolvedName) = withContext(Dispatchers.IO) {
                val sysUri = RingtoneResolver.resolveSystemRingtoneUriForSlot(context, slot, slotSubId)
                val title = sysUri?.let { RingtoneResolver.resolveUriTitle(context, it) }.orEmpty()
                sysUri to title.ifBlank { context.getString(R.string.ringtone_system_default) }
            }
            systemSlotUri = resolvedUri
            systemSlotName = resolvedName
        }

        RingtoneSelectionDialog(
            slotTitle = slotTitle,
            systemDefaultName = systemSlotName.ifBlank { stringResource(R.string.ringtone_system_default) },
            onFollowSystem = {
                viewModel.clearSimRingtoneToSystemDefault(slot)
                dialogSlot = null
            },
            onChooseSystem = {
                pendingPickerSlot = slot
                dialogSlot = null
                val existingUri = when {
                    slotConfiguredUri == RingtoneResolver.RINGTONE_SILENT_SENTINEL -> null
                    slotConfiguredUri.startsWith(RingtoneResolver.RINGTONE_LOCAL_FILE_PREFIX) -> null
                    slotConfiguredUri.isNotBlank() -> RingtoneResolver.parseValidRingtoneUri(slotConfiguredUri)
                    else -> systemSlotUri
                }
                val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, slotTitle)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                }
                val canLaunchSystemPicker = try {
                    pickerIntent.resolveActivity(context.packageManager) != null
                } catch (t: Throwable) {
                    DebugLog.w(RINGTONE_SECTION_TAG, "Failed resolving system ringtone picker activity", t)
                    false
                }
                if (canLaunchSystemPicker) {
                    try {
                        systemPickerLauncher.launchWithReLockBypass(pickerIntent)
                    } catch (t: Throwable) {
                        DebugLog.w(RINGTONE_SECTION_TAG, "Failed launching system ringtone picker", t)
                        fallbackListSlot = slot
                    }
                } else {
                    fallbackListSlot = slot
                }
            },
            onChooseFile = {
                pendingPickerSlot = slot
                dialogSlot = null
                try {
                    audioFileLauncher.launchWithReLockBypass(arrayOf("audio/*"))
                } catch (t: Throwable) {
                    DebugLog.w(RINGTONE_SECTION_TAG, "Failed launching custom audio document picker", t)
                    Toast.makeText(
                        context,
                        context.getString(R.string.ringtone_custom_import_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onSelectSilent = {
                viewModel.updateSimRingtone(slot, RingtoneResolver.RINGTONE_SILENT_SENTINEL, "")
                dialogSlot = null
            },
            onDismiss = { dialogSlot = null }
        )
    }

    fallbackListSlot?.let { slot ->
        val slotTitle = if (slot == 2) sim2RowTitle else sim1RowTitle
        val slotConfiguredUri = if (slot == 2) sim2Uri else sim1Uri
        BuiltInRingtoneListDialog(
            slotTitle = slotTitle,
            initialSelectedUri = RingtoneResolver.parseValidRingtoneUri(slotConfiguredUri),
            onConfirm = { pickedUri ->
                viewModel.setSimSystemRingtoneUri(slot, pickedUri)
                fallbackListSlot = null
            },
            onDismiss = { fallbackListSlot = null }
        )
    }
}

@Composable
private fun buildSlotRingtoneTitle(
    isDualSim: Boolean,
    slot: Int,
    simInfo: SimAccountInfo?,
    customSimLabels: Map<Int, String>
): String {
    if (!isDualSim) {
        return stringResource(R.string.settings_phone_ringtone)
    }
    val customLabel = simInfo?.let { customSimLabels[it.subscriptionId] }?.trim().orEmpty()
    val slotLabel = customLabel.ifBlank { stringResource(R.string.label_sim_slot, slot) }
    val carrier = simInfo?.carrierName?.trim().orEmpty()
    val isCarrierDistinct = carrier.isNotBlank() &&
        !carrier.equals(slotLabel, ignoreCase = true) &&
        !carrier.equals("SIM $slot", ignoreCase = true) &&
        !carrier.equals("Carrier", ignoreCase = true) &&
        !carrier.equals("Mobile Network", ignoreCase = true)
    return if (isCarrierDistinct) {
        stringResource(R.string.settings_sim_ringtone_title_with_carrier, slotLabel, carrier)
    } else {
        stringResource(R.string.settings_sim_ringtone_title, slotLabel)
    }
}

@Composable
private fun RingtoneSlotRow(
    slot: Int,
    title: String,
    subtitle: String,
    isSilent: Boolean,
    hasCustomOverride: Boolean,
    onClick: () -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                onClick()
            }
            .testTag("ringtone_sim_${slot}_row")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(MaterialTheme.shapes.small)
                .background(
                    if (isSilent) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isSilent) Icons.Default.NotificationsOff else Icons.Default.MusicNote,
                contentDescription = null,
                tint = if (isSilent) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (hasCustomOverride) {
            IconButton(
                onClick = onReset,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("ringtone_sim_${slot}_reset_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.ringtone_reset_desc),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun RingtoneSelectionDialog(
    slotTitle: String,
    systemDefaultName: String,
    onFollowSystem: () -> Unit,
    onChooseSystem: () -> Unit,
    onChooseFile: () -> Unit,
    onSelectSilent: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.ringtone_dialog_title, slotTitle),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RingtoneOptionRow(
                    title = stringResource(R.string.ringtone_option_follow_system),
                    subtitle = stringResource(R.string.ringtone_option_follow_system_sub, systemDefaultName),
                    icon = Icons.Default.SettingsBackupRestore,
                    tag = "ringtone_option_follow_system",
                    onClick = onFollowSystem
                )
                RingtoneOptionRow(
                    title = stringResource(R.string.ringtone_option_choose_system),
                    subtitle = stringResource(R.string.ringtone_option_choose_system_sub),
                    icon = Icons.Default.LibraryMusic,
                    tag = "ringtone_option_choose_system",
                    onClick = onChooseSystem
                )
                RingtoneOptionRow(
                    title = stringResource(R.string.ringtone_option_choose_file),
                    subtitle = stringResource(R.string.ringtone_option_choose_file_sub),
                    icon = Icons.Default.AudioFile,
                    tag = "ringtone_option_choose_file",
                    onClick = onChooseFile
                )
                RingtoneOptionRow(
                    title = stringResource(R.string.ringtone_option_silent),
                    subtitle = stringResource(R.string.ringtone_option_silent_sub),
                    icon = Icons.Default.NotificationsOff,
                    tag = "ringtone_option_silent",
                    onClick = onSelectSilent
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}

@Composable
private fun RingtoneOptionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        onClick = {
            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
            onClick()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BuiltInRingtoneListDialog(
    slotTitle: String,
    initialSelectedUri: Uri?,
    onConfirm: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var isLoading by remember { mutableStateOf(true) }
    var ringtones by remember { mutableStateOf<List<Pair<String, Uri>>>(emptyList()) }
    var selectedUri by remember { mutableStateOf(initialSelectedUri) }
    var previewRingtone by remember { mutableStateOf<Ringtone?>(null) }

    LaunchedEffect(context) {
        ringtones = withContext(Dispatchers.IO) {
            RingtoneResolver.loadAvailableSystemRingtones(context)
        }
        if (selectedUri == null) {
            selectedUri = ringtones.firstOrNull()?.second
        }
        isLoading = false
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                previewRingtone?.stop()
            } catch (t: Throwable) {
                DebugLog.w(RINGTONE_SECTION_TAG, "Failed stopping ringtone preview on dispose", t)
            }
            previewRingtone = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.ringtone_dialog_title, slotTitle),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                ringtones.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.ringtone_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(
                            items = ringtones,
                            key = { (_, uri) -> uri.toString() }
                        ) { (title, uri) ->
                            val isSelected = selectedUri == uri
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                        } else {
                                            Color.Transparent
                                        }
                                    )
                                    .clickable {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        selectedUri = uri
                                        try {
                                            previewRingtone?.stop()
                                            previewRingtone = RingtoneManager.getRingtone(context, uri)?.apply {
                                                audioAttributes = AudioAttributes.Builder()
                                                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                                    .build()
                                                play()
                                            }
                                        } catch (t: Throwable) {
                                            DebugLog.w(RINGTONE_SECTION_TAG, "Failed playing selected ringtone preview", t)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isSelected) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!isLoading && selectedUri != null) {
                TextButton(
                    onClick = {
                        selectedUri?.let { uri -> onConfirm(uri) }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.btn_save))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}
