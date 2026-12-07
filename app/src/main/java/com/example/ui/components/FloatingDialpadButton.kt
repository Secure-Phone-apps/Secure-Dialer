/*
 * Copyright (C) 2026 MovStore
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

package com.example.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AppShapes
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.tactileScale
import com.example.util.RichHapticEngine

@Composable
fun FloatingDialpadButton(
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val scale by MotionTokens.rememberTactilePressScale(
        interactionSource = interactionSource,
        pressedScale = MotionTokens.FAB_PRESS_SCALE,
        animationSpec = MotionTokens.tactileSurfaceSpring(),
        label = "dialpad_fab_scale"
    )

    FloatingActionButton(
        onClick = {
            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
            onClick()
        },
        interactionSource = interactionSource,
        shape = AppShapes.Keypad,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .tactileScale(scale)
            .testTag("dialpad_fab")
    ) {
        Icon(
            imageVector = Icons.Default.Call,
            contentDescription = stringResource(R.string.desc_open_dialpad),
            modifier = Modifier.size(24.dp)
        )
    }
}
