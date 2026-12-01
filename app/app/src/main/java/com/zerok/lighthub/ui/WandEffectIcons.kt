package com.zerok.lighthub.ui

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Bomb
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.CloudLightning
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.HeartPulse
import com.composables.icons.lucide.LightbulbOff
import com.composables.icons.lucide.PartyPopper
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Siren
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Tv
import com.composables.icons.lucide.Zap
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerok.lighthub.driver.nanlink.NanlinkEffect

/** Line-style icons matching the categories used by the NANLINK wand app. */
@Composable
internal fun WandEffectIcon(effect: NanlinkEffect, modifier: Modifier = Modifier) {
    when (effect) {
        NanlinkEffect.HUE_LOOP -> Icon(Lucide.RefreshCw, null, modifier)
        NanlinkEffect.FLASH -> Icon(Lucide.Zap, null, modifier)
        NanlinkEffect.PULSE -> Icon(Lucide.HeartPulse, null, modifier)
        NanlinkEffect.STORM -> Icon(Lucide.CloudLightning, null, modifier)
        NanlinkEffect.POLICE -> Icon(Lucide.Siren, null, modifier)
        NanlinkEffect.TV -> Icon(Lucide.Tv, null, modifier)
        NanlinkEffect.PAPARAZZI -> Icon(Lucide.Camera, null, modifier)
        NanlinkEffect.FIRE -> Icon(Lucide.Flame, null, modifier)
        NanlinkEffect.PARTY -> Icon(Lucide.PartyPopper, null, modifier)
        NanlinkEffect.BAD_BULB -> Icon(Lucide.LightbulbOff, null, modifier)
        NanlinkEffect.FIREWORK -> Icon(Lucide.Sparkles, null, modifier)
        NanlinkEffect.EXPLOSION -> Icon(Lucide.Bomb, null, modifier)
    }
}
