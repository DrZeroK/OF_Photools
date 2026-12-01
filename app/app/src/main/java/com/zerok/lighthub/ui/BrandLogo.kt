package com.zerok.lighthub.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerok.lighthub.R
import com.zerok.lighthub.core.model.Brand

/**
 * 品牌标：白底圆角牌位 + 各家官方 logo（`res/drawable-xxhdpi/logo_*.png`）。
 *
 * 图片来源：南光（cdn-aliyun.nanlite.com）、神牛（godox.com 的 logo.svg 转位图）、
 * 利亚迪（liyadifoto.com）、影器（in-kee.com）、amaran/aputure、金贝、唯卓仕、智云、
 * 优篮子、永诺、印迹（ifootage）的官方字标。
 * 过曝 BSC 没有公开的官方 logo，退回自绘字标。
 */
private fun logoRes(brand: Brand): Int? = when (brand) {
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

/** 超宽字标（>4:1）留边收窄，否则在固定牌位里会被压得很小。 */
private fun horizontalPadFactor(brand: Brand): Float = when (brand) {
    Brand.VILTROX -> 0.05f
    Brand.NANLINK, Brand.LUMIN, Brand.AMARAN -> 0.09f
    else -> 0.14f
}

@Composable
fun BrandLogo(brand: Brand, height: Dp = 34.dp) {
    val res = logoRes(brand)
    Box(
        modifier = Modifier
            .height(height)
            .width(height * 1.8f)
            .clip(RoundedCornerShape(height * 0.26f))
            .background(Color(0xFFF7F7F8)),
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
                color = Color(0xFF2B3238),
                fontSize = (height.value * 0.3f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
