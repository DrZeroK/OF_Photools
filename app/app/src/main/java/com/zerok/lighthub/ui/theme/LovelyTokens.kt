package com.zerok.lighthub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * lovelymaid（iOS 26 风格组件库）设计规范的 Compose 映射。
 *
 * 只移植**设计语言**，不移植 Vue 组件：颜色、圆角、阴影、触控尺寸、动效时长集中在此，
 * 其余仍走 [MaterialTheme.colorScheme] 跟随明暗外观，元火红继续作为品牌主色。
 *
 * 性能红线：地图是每帧重绘的 GL Surface，任何 `Modifier.blur` / `RenderEffect`
 * 都会让每层浮板每帧对底图重做模糊合成，是卡顿放大器。面板一律用
 * `surface.copy(alpha = PanelAlpha)` 的「伪玻璃」+ 一次性软阴影，零额外合成开销。
 *
 * 动效只作用于 alpha / translation，不改 width / height 等布局属性，避免 reflow。
 * 下列时长沿用改动前已调好的数值，本次只做集中管理，不改变观感。
 */
object LovelyTokens {

    // ---- 形状：对齐 lovelymaid 的 SideBar / ContentBar / TabBar / Form ----
    val PanelShape: Shape = RoundedCornerShape(20.dp)
    val ControlShape: Shape = RoundedCornerShape(12.dp)
    val SelectedShape: Shape = RoundedCornerShape(12.dp)
    val SegmentShape: Shape = RoundedCornerShape(13.dp)
    val PillShape: Shape = RoundedCornerShape(16.dp)
    val CompassShape: Shape = RoundedCornerShape(24.dp)
    val TagShape: Shape = RoundedCornerShape(8.dp)
    val SmallTagShape: Shape = RoundedCornerShape(6.dp)
    val FieldShape: Shape = RoundedCornerShape(10.dp)
    val EditorCardShape: Shape = RoundedCornerShape(14.dp)

    // ---- 尺寸：HIG 44dp 最小触控目标 ----
    val TouchTarget: Dp = 44.dp
    val SearchBarHeight: Dp = 46.dp
    val ButtonStackWidth: Dp = 44.dp
    val PanelElevation: Dp = 12.dp

    // ---- 伪玻璃与阴影 ----
    const val PanelAlpha = 0.96f
    const val ScrimAlpha = 0.10f
    val ShadowAmbient: Color = Color.Black.copy(alpha = 0.10f)
    val ShadowSpot: Color = Color.Black.copy(alpha = 0.22f)

    // ---- 语义色：蓝色只用于交互 / 定位 / 状态指示，不替代品牌红 ----
    val InteractiveBlueLight: Color = Color(0xFF007AFF)
    val InteractiveBlueDark: Color = Color(0xFF0A84FF)
    val NorthRed: Color = Color(0xFFFF3B30)

    // ---- 动效时长（ms）----
    const val FadeInMs = 180
    const val FadeOutMs = 120
    const val HintFadeInMs = 180
    const val HintFadeOutMs = 160
    const val SwapFadeInMs = 200
    const val SwapFadeOutMs = 125
    const val SwapSlideInMs = 240
    const val SwapSlideOutMs = 170
    const val SwapDelayMs = 35
    const val SwapSizeMs = 240
    const val CrosshairFadeInMs = 160
    const val CrosshairFadeOutMs = 130
    const val TabSelectMs = 120
}

/** lovelymaid 的交互蓝：只用于定位、链接与状态指示；品牌主色仍是元火红。 */
val ColorScheme.interactiveBlue: Color
    @Composable get() = if (LocalDarkAppearance.current) {
        LovelyTokens.InteractiveBlueDark
    } else {
        LovelyTokens.InteractiveBlueLight
    }
