package com.zerok.lighthub.core.model

import com.zerok.lighthub.protocol.ffi.ProductOptionRecord
import com.zerok.lighthub.protocol.ffi.catalogDefaultLydMode2
import com.zerok.lighthub.protocol.ffi.catalogLydMode2
import com.zerok.lighthub.protocol.ffi.catalogOf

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

/** 型号表本身在 Rust 协议核心里（protocol/src/catalog.rs），各端共用；这里只做一次转换并缓存。 */
object ProductCatalog {

    private val byBrand: Map<Brand, List<ProductOption>> by lazy {
        Brand.entries.associateWith { brand -> catalogOf(brand.name).map { it.toModel() } }
    }

    private val lydMode2: List<ProductOption> by lazy { catalogLydMode2().map { it.toModel() } }

    private val defaultLydMode2: ProductOption by lazy { catalogDefaultLydMode2().toModel() }

    fun of(brand: Brand): List<ProductOption> = byBrand.getValue(brand)

    /** MODE2 详情页三点菜单里的型号列表。 */
    fun lydMode2(): List<ProductOption> = lydMode2

    /** 老设备 / 刚添加的设备没有 model 字段时，默认按最后一项（通用全功能）处理。 */
    fun defaultLydMode2(): ProductOption = defaultLydMode2

    /** 只有一个候选时不必让用户多走一步。 */
    fun single(brand: Brand): ProductOption? = of(brand).singleOrNull()

    private fun ProductOptionRecord.toModel() = ProductOption(
        model = model,
        detail = detail,
        capabilities = capabilities.mapTo(LinkedHashSet()) { Capability.valueOf(it) },
        minKelvin = minKelvin,
        maxKelvin = maxKelvin,
        namePrefix = namePrefix,
    )
}

/**
 * 把选中的型号应用到设备上：只改能力、色温范围与型号标记，
 * 保留 id / name / CH / 分组 / 地址，避免切换型号后广播地址丢失。
 */
fun LightDevice.withLydModel(product: ProductOption): LightDevice = copy(
    model = product.model,
    capabilities = product.capabilities,
    minKelvin = product.minKelvin,
    maxKelvin = product.maxKelvin,
)

/** 当前型号；未记录的旧设备按通用全功能型号处理。 */
fun LightDevice.currentLydModel(): ProductOption =
    ProductCatalog.lydMode2().firstOrNull { it.model == model }
        ?: ProductCatalog.defaultLydMode2()
