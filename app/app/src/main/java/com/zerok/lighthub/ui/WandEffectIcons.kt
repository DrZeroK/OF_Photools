package com.zerok.lighthub.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerok.lighthub.driver.nanlink.NanlinkEffect

/** Line-style icons matching the categories used by the NANLINK wand app. */
@Composable
internal fun WandEffectIcon(effect: NanlinkEffect, modifier: Modifier = Modifier) {
    when (effect) {
        NanlinkEffect.HUE_LOOP -> Icon(Icons.Outlined.Autorenew, null, modifier)
        NanlinkEffect.FLASH -> Icon(Icons.Outlined.AutoAwesome, null, modifier)
        NanlinkEffect.PULSE -> Icon(Icons.Outlined.MonitorHeart, null, modifier)
        NanlinkEffect.STORM -> Icon(Icons.Outlined.Thunderstorm, null, modifier)
        NanlinkEffect.POLICE -> Icon(Icons.Outlined.DirectionsCar, null, modifier)
        NanlinkEffect.TV -> Icon(Icons.Outlined.Tv, null, modifier)
        NanlinkEffect.PAPARAZZI -> Icon(Icons.Outlined.PhotoCamera, null, modifier)
        NanlinkEffect.FIRE -> Icon(Icons.Outlined.LocalFireDepartment, null, modifier)
        NanlinkEffect.PARTY -> Icon(Icons.Outlined.Celebration, null, modifier)
        NanlinkEffect.BAD_BULB -> Icon(Icons.Outlined.Lightbulb, null, modifier)
        NanlinkEffect.FIREWORK -> Icon(Icons.Outlined.Whatshot, null, modifier)
        NanlinkEffect.EXPLOSION -> Icon(Icons.Outlined.BlurOn, null, modifier)
    }
}
