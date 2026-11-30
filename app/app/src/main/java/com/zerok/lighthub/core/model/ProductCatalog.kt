package com.zerok.lighthub.core.model

/**
 * 「添加新设备」第二步的产品表：同一品牌下不同型号的可控能力、色温范围不一样，
 * 选完产品后再进入配网 / 扫描，设备就按这张表里声明的能力建。
 *
 * @param model 列表上显示的产品名，也用作默认设备名（如「影器 GC150」）。
 * @param detail 副标题：功率、色温范围等。
 */
data class ProductOption(
    val model: String,
    val detail: String,
    val capabilities: Set<Capability>,
    val minKelvin: Int = 2700,
    val maxKelvin: Int = 6500,
    /** 扫描到的广播名直接拼在这个前缀后面；null 表示直接用广播名。 */
    val namePrefix: String? = null,
)

object ProductCatalog {

    // 南光：wand 豌豆是全彩棒灯（RGBW，2700–7500K，G/M ±150，13 种场景特效）；
    // 其余型号按 NANLINK 通用双色温处理。
    private val NANLINK = listOf(
        ProductOption(
            model = "wand 豌豆",
            detail = "全彩棒灯 · 2700–7500K · G/M ±150 · 场景特效",
            capabilities = setOf(
                Capability.BRIGHTNESS, Capability.CCT, Capability.GM,
                Capability.HSI, Capability.EFFECTS,
            ),
            minKelvin = 2700,
            maxKelvin = 7500,
            namePrefix = "南光 ",
        ),
        ProductOption(
            model = "其它南光灯具",
            detail = "双色温 · 2700–6500K",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT),
            namePrefix = "南光 ",
        ),
    )

    // 影器 GCSYNC：全部走同一套 16 字节广播帧。所有型号都有特效（白光组 M1–M12），
    // 差别只在色温是否可调、有没有彩色（HSI + 彩色特效组 M21–M24）。
    private val GCSYNC = listOf(
        ProductOption(
            model = "GC150",
            detail = "150W 双色温 · 2700–6500K · 特效 M1–M12",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
            namePrefix = "影器 ",
        ),
        ProductOption(
            model = "GC60（单色温）",
            detail = "60W · 色温固定 5600K · 特效 M1–M12",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.EFFECTS),
            minKelvin = 5600,
            maxKelvin = 5600,
            namePrefix = "影器 ",
        ),
        ProductOption(
            model = "GC60（双色温）",
            detail = "60W 双色温 · 2700–6500K · 特效 M1–M12",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
            namePrefix = "影器 ",
        ),
        ProductOption(
            model = "GC30",
            detail = "30W 双色温 · 2700–6500K · 特效 M1–M12",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
            namePrefix = "影器 ",
        ),
        ProductOption(
            model = "GCA30C",
            detail = "金乌 Air 30C RGB 气柱灯 · 2700–6500K · 特效 M1–M12 + 彩色 M21–M24",
            capabilities = setOf(
                Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS,
            ),
            namePrefix = "影器 ",
        ),
        ProductOption(
            model = "其它 GC 灯具",
            detail = "亮度 / 色温 / HSI / 特效（型号决定特效组）",
            capabilities = setOf(
                Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS,
            ),
            namePrefix = "影器 ",
        ),
    )

    // 轻装时代 / 利亚迪 LTF：Mi150 是 150W 双色温板灯。
    private val LTF = listOf(
        ProductOption(
            model = "Mi150（双色温）",
            detail = "150W 双色温 · 2700–6500K",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT),
            namePrefix = "轻装时代 ",
        ),
        ProductOption(
            model = "其它 LTF / LYD 灯具",
            detail = "双色温 + 全彩 + 特效（按广播帧能力）",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
            namePrefix = "轻装时代 ",
        ),
    )

    fun of(brand: Brand): List<ProductOption> = when (brand) {
        Brand.NANLINK -> NANLINK
        Brand.GCSYNC -> GCSYNC
        Brand.LTF -> LTF
        else -> emptyList()
    }

    /** 只有一个候选时不必让用户多走一步。 */
    fun single(brand: Brand): ProductOption? = of(brand).takeIf { it.size == 1 }?.first()
}
