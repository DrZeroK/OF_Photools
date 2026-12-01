package com.zerok.lighthub.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerok.lighthub.R
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.ui.theme.LocalDarkAppearance

/**
 * 品牌标：牌位 + 各家官方 logo（`res/drawable-xxhdpi/logo_*.png`）。
 *
 * 图片来源：南光（cdn-aliyun.nanlite.com）、神牛（godox.com 的 logo.svg 转位图）、
 * 利亚迪（liyadifoto.com）、影器（in-kee.com）、amaran/aputure、金贝、唯卓仕、智云、
 * 优篮子、永诺、印迹（ifootage）的官方字标。全部已去白底（透明 PNG）。
 * 过曝 BSC 没有公开的官方 logo，退回自绘字标。
 *
 * 深色模式：牌位底色变成 #1F1F21，黑色/深色字标只剩 ≈1.2:1 对比度，等于看不见，
 * 所以 11 家全部备了 `*_white` 反白版（纯白剪影，alpha 与原图一致）。默认深色一律用白版，
 * 整套视觉更统一；想退回"只反白深色字标、彩色品牌保留品牌色"，把
 * [WHITE_IN_DARK_ALL] 改成 false 即可，白版资源都在，不会缺图。
 */

/** true：深色模式 11 家全用白版；false：只反白对比度不足的几家（见 [KEEP_COLOR_IN_DARK]）。 */
private const val WHITE_IN_DARK_ALL = true

/** 主色在深牌位 #1F1F21 上对比度 ≥3:1，只有 [WHITE_IN_DARK_ALL] = false 时才保留品牌色。 */
private val KEEP_COLOR_IN_DARK = setOf(
    Brand.NANLINK, Brand.GODOX, Brand.JINBEI, Brand.ULANZI, Brand.ZHIYUN,
)

private fun logoRes(brand: Brand, dark: Boolean): Int? {
    val useWhite = dark && (WHITE_IN_DARK_ALL || brand !in KEEP_COLOR_IN_DARK)
    return if (useWhite) whiteLogoRes(brand) else colorLogoRes(brand)
}

private fun colorLogoRes(brand: Brand): Int? = when (brand) {
    Brand.NANLINK -> R.drawable.logo_nanlite
    Brand.LTF -> R.drawable.logo_lyd
    Brand.AMARAN -> R.drawable.logo_amaran
    Brand.GCSYNC -> R.drawable.logo_inkee
    Brand.GODOX -> R.drawable.logo_godox
    Brand.LUMIN -> R.drawable.logo_ifootage
    Brand.JINBEI -> R.drawable.logo_jinbei
    Brand.VILTROX -> R.drawable.logo_viltrox
    Brand.ZHIYUN -> R.drawable.logo_zhiyun
    Brand.ULANZI -> R.drawable.logo_ulanzi
    Brand.YONGNUO -> R.drawable.logo_yongnuo
    Brand.SJTY, Brand.ELFIN -> null
}

private fun whiteLogoRes(brand: Brand): Int? = when (brand) {
    Brand.NANLINK -> R.drawable.logo_nanlite_white
    Brand.LTF -> R.drawable.logo_lyd_white
    Brand.AMARAN -> R.drawable.logo_amaran_white
    Brand.GCSYNC -> R.drawable.logo_inkee_white
    Brand.GODOX -> R.drawable.logo_godox_white
    Brand.LUMIN -> R.drawable.logo_ifootage_white
    Brand.JINBEI -> R.drawable.logo_jinbei_white
    Brand.VILTROX -> R.drawable.logo_viltrox_white
    Brand.ZHIYUN -> R.drawable.logo_zhiyun_white
    Brand.ULANZI -> R.drawable.logo_ulanzi_white
    Brand.YONGNUO -> R.drawable.logo_yongnuo_white
    Brand.SJTY, Brand.ELFIN -> null
}

/** 超宽字标（>4:1）留边收窄，否则在固定牌位里会被压得很小。 */
private fun horizontalPadFactor(brand: Brand): Float = when (brand) {
    Brand.VILTROX -> 0.05f
    Brand.NANLINK, Brand.LUMIN, Brand.AMARAN -> 0.09f
    else -> 0.14f
}

@Composable
fun BrandLogo(brand: Brand, height: Dp = 34.dp) {
    val dark = LocalDarkAppearance.current
    val res = logoRes(brand, dark)
    Box(
        modifier = Modifier
            .height(height)
            .width(height * 1.8f)
            .clip(RoundedCornerShape(height * 0.26f))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        if (res != null) {
            Image(
                painter = painterResource(res),
                contentDescription = brand.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = height * horizontalPadFactor(brand),
                        vertical = height * 0.18f,
                    ),
            )
        } else {
            Text(
                text = if (brand == Brand.ELFIN) "ELFIN" else "BSC",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = (height.value * 0.3f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
