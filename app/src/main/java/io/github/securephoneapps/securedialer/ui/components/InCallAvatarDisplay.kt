/*
 * Copyright (C) 2026 Secure-Phone-apps
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package io.github.securephoneapps.securedialer.ui.components

import android.telecom.Call
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.getAvatarShape
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens

@Composable
fun InCallAvatarDisplay(
    participants: List<Pair<String, String>>,
    contactName: String,
    contactNumber: String,
    contacts: List<Contact>,
    avatarShapeType: String = "squircle",
    isConference: Boolean = false,
    callState: Int = Call.STATE_ACTIVE
) {
    val context = LocalContext.current

    val matchedContact = remember(contactNumber, contacts) {
        if (contactNumber.isNotBlank()) {
            ContactCache.getContact(contactNumber) 
                ?: contacts.find { 
                    val cleanContactNum = it.number.filter { c -> c.isDigit() }
                    val cleanTarget = contactNumber.filter { c -> c.isDigit() }
                    cleanContactNum.isNotEmpty() && cleanTarget.isNotEmpty() && 
                        (cleanContactNum == cleanTarget || cleanContactNum.takeLast(10) == cleanTarget.takeLast(10))
                }
        } else null
    }

    val pName = participants.firstOrNull()?.first ?: contactName
    val isSaved = matchedContact != null || (pName != contactNumber && pName != "Unknown" && pName.isNotBlank() && pName.any { it.isLetter() })
    var imageLoadFailed by remember(matchedContact?.photoUri) { mutableStateOf(false) }

    val isMultiParty = isConference || participants.size > 1

    val bgColor = when {
        isMultiParty -> MaterialTheme.colorScheme.primaryContainer
        matchedContact != null -> matchedContact.avatarBg
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val textColor = when {
        isMultiParty -> MaterialTheme.colorScheme.onPrimaryContainer
        matchedContact != null -> matchedContact.avatarTextColor
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val avatarSize = LocalAdaptiveLayout.current.inCallAvatarSize
    val iconSize = avatarSize * 0.5f
    val isEnding = callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING
    val isPreConnect = callState == Call.STATE_DIALING ||
        callState == Call.STATE_RINGING ||
        callState == Call.STATE_CONNECTING ||
        callState == Call.STATE_NEW ||
        callState == Call.STATE_SELECT_PHONE_ACCOUNT

    val avatarScale = animateFloatAsState(
        targetValue = if (isEnding) 0.94f else 1.0f,
        animationSpec = MotionTokens.avatarCallStateSpring(),
        label = "avatar_call_state_scale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "avatar_preconnect_pulse")
    val pulseScale = infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "avatar_halo_scale"
    )
    val pulseAlpha = infiniteTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "avatar_halo_alpha"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.graphicsLayer {
            val s = avatarScale.value
            scaleX = s
            scaleY = s
        }
    ) {
        if (isPreConnect) {
            Surface(
                modifier = Modifier
                    .size(avatarSize)
                    .graphicsLayer {
                        val s = pulseScale.value
                        scaleX = s
                        scaleY = s
                        alpha = pulseAlpha.value
                    },
                shape = AppShapes.Avatar,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            ) {}
        }

        Surface(
            modifier = Modifier.size(avatarSize),
            shape = AppShapes.Avatar,
            color = bgColor
        ) {
            Box(contentAlignment = Alignment.Center) {
            if (isMultiParty) {
                Icon(
                    imageVector = AppTelephonyIcons.Groups,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(if (avatarSize < 90.dp) 36.dp else 48.dp)
                )
            } else if (matchedContact != null && matchedContact.photoUri.isNotEmpty() && !imageLoadFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(matchedContact.photoUri)
                        .size(256, 256)
                        .crossfade(true)
                        .build(),
                    contentDescription = pName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { imageLoadFailed = true }
                )
            } else {
                if (isSaved) {
                    Text(
                        text = getInitials(pName),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = if (avatarSize < 90.dp) 28.sp else 44.sp
                        ),
                        color = textColor
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = textColor,
                        modifier = Modifier.size(iconSize)
                    )
                }
            }
        }
        }
    }
}