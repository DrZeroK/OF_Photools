package com.zerok.lighthub.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「添加新设备」第二步的产品表：[ProductCatalog]。 */
class ProductCatalogTest {

    @Test
    fun gcsyncModels() {
        val models = ProductCatalog.of(Brand.GCSYNC).map { it.model }
        listOf("GC150", "GC60（单色温）", "GC60（双色温）", "GC30", "GCA30C").forEach {
            assertTrue("缺少 $it", models.contains(it))
        }
    }

    @Test
    fun gc60MonoHasNoCct() {
        val mono = ProductCatalog.of(Brand.GCSYNC).first { it.model == "GC60（单色温）" }
        assertEquals(setOf(Capability.BRIGHTNESS, Capability.EFFECTS), mono.capabilities)
        assertEquals(5600, mono.minKelvin)
        assertEquals(5600, mono.maxKelvin)
    }

    @Test
    fun everyGcsyncModelHasEffects() {
        ProductCatalog.of(Brand.GCSYNC).filter { it.model != "其它 GC 灯具" }.forEach {
            assertTrue("${it.model} 缺特效", it.capabilities.contains(Capability.EFFECTS))
        }
        // 只有彩色灯（HSI）才用得到彩色特效组
        val rgb = ProductCatalog.of(Brand.GCSYNC).first { it.model == "GCA30C" }
        assertTrue(rgb.capabilities.containsAll(setOf(Capability.HSI, Capability.EFFECTS)))
        val mono = ProductCatalog.of(Brand.GCSYNC).first { it.model == "GC60（单色温）" }
        assertFalse(mono.capabilities.contains(Capability.HSI))
    }

    @Test
    fun gc150AndBiColorHaveCct() {
        val list = ProductCatalog.of(Brand.GCSYNC)
        listOf("GC150", "GC60（双色温）", "GC30").forEach { model ->
            val p = list.first { it.model == model }
            assertTrue(model, p.capabilities.contains(Capability.CCT))
            assertEquals(2700, p.minKelvin)
            assertEquals(6500, p.maxKelvin)
        }
    }

    @Test
    fun gca30cIsRgb() {
        val air = ProductCatalog.of(Brand.GCSYNC).first { it.model == "GCA30C" }
        assertTrue(air.capabilities.contains(Capability.HSI))
        assertTrue(air.capabilities.contains(Capability.CCT))
    }

    @Test
    fun nanlinkWand() {
        val wand = ProductCatalog.of(Brand.NANLINK).first { it.model == "wand 豌豆" }
        assertTrue(wand.capabilities.containsAll(
            setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM, Capability.HSI, Capability.EFFECTS),
        ))
        assertEquals(2700, wand.minKelvin)
        assertEquals(7500, wand.maxKelvin)
    }

    @Test
    fun ltfMi150() {
        val mi = ProductCatalog.of(Brand.LTF).first { it.model == "Mi150（双色温）" }
        assertEquals(setOf(Capability.BRIGHTNESS, Capability.CCT), mi.capabilities)
        assertFalse(mi.capabilities.contains(Capability.HSI))
    }

    @Test
    fun brandsWithoutCatalogAreSkipped() {
        assertTrue(ProductCatalog.of(Brand.GODOX).isEmpty())
        assertNull(ProductCatalog.single(Brand.GODOX))
        assertNull("多型号时不该自动选中", ProductCatalog.single(Brand.GCSYNC))
    }

    @Test
    fun everyProductIsWellFormed() {
        Brand.entries.forEach { brand ->
            ProductCatalog.of(brand).forEach { p ->
                assertTrue("${brand.name}/${p.model} 没能力", p.capabilities.isNotEmpty())
                assertTrue("${brand.name}/${p.model} 色温范围反了", p.minKelvin <= p.maxKelvin)
                if (!p.capabilities.contains(Capability.CCT)) {
                    assertEquals("${brand.name}/${p.model} 无 CCT 时色温应固定", p.minKelvin, p.maxKelvin)
                }
                assertTrue("${brand.name}/${p.model} 名称重复", ProductCatalog.of(brand).count { it.model == p.model } == 1)
            }
        }
    }

    // ---- MODE2 详情页「切换设备型号」 ----

    private fun mode2Device(model: String? = null) = LightDevice(
        id = "custom:ltf:mode2:CH07-C",
        name = "轻装时代 CH07-C",
        brand = Brand.LTF,
        address = "",
        capabilities = setOf(
            Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS,
        ),
        minKelvin = 2500,
        maxKelvin = 9900,
        lydAddress = LydAddress(7, 'C'),
        model = model,
    )

    @Test
    fun lydMode2HasTwoModelsAndIsWellFormed() {
        val models = ProductCatalog.lydMode2()
        assertEquals(2, models.size)
        models.forEach { p ->
            assertTrue("${p.model} 没能力", p.capabilities.isNotEmpty())
            assertTrue("${p.model} 色温范围反了", p.minKelvin <= p.maxKelvin)
        }
        assertEquals(models.last(), ProductCatalog.defaultLydMode2())
    }

    @Test
    fun lydMi150HasCctAndEffectsButNoColour() {
        val mi150 = ProductCatalog.lydMode2().first { it.model == "Mi150（双色温）" }
        assertEquals(setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS), mi150.capabilities)
        assertEquals(2700, mi150.minKelvin)
        assertEquals(6500, mi150.maxKelvin)
    }

    @Test
    fun lydGenericCoversFullProtocolRange() {
        val generic = ProductCatalog.defaultLydMode2()
        assertEquals("其它 LTF / LYD 灯具", generic.model)
        assertEquals(
            setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
            generic.capabilities,
        )
        assertEquals(2500, generic.minKelvin)
        assertEquals(9900, generic.maxKelvin)
    }

    @Test
    fun applyingModelKeepsChGroupIdAndName() {
        val before = mode2Device()
        val after = before.withLydModel(ProductCatalog.lydMode2().first())
        assertEquals(before.id, after.id)
        assertEquals(before.name, after.name)
        assertEquals(before.address, after.address)
        assertSame(before.lydAddress, after.lydAddress)
        assertEquals("Mi150（双色温）", after.model)
        assertEquals(setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS), after.capabilities)
        assertEquals(2700, after.minKelvin)
        assertEquals(6500, after.maxKelvin)
        // 原设备不可变，不能就地改掉列表里的对象。
        assertNull(before.model)
        assertEquals(9900, before.maxKelvin)
    }

    @Test
    fun switchingBackRestoresFullCapabilities() {
        val compact = mode2Device().withLydModel(ProductCatalog.lydMode2().first())
        val restored = compact.withLydModel(ProductCatalog.defaultLydMode2())
        assertEquals(
            setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
            restored.capabilities,
        )
        assertEquals(2500, restored.minKelvin)
        assertEquals(9900, restored.maxKelvin)
        assertEquals(LydAddress(7, 'C'), restored.lydAddress)
    }

    @Test
    fun currentModelFallsBackForLegacyAndUnknownModel() {
        assertEquals(ProductCatalog.defaultLydMode2().model, mode2Device().currentLydModel().model)
        assertEquals(
            ProductCatalog.defaultLydMode2().model,
            mode2Device("早已下架的型号").currentLydModel().model,
        )
    }

    @Test
    fun currentModelRespectsSelection() {
        val device = mode2Device("Mi150（双色温）")
        assertEquals("Mi150（双色温）", device.currentLydModel().model)
        assertEquals(3, device.currentLydModel().capabilities.size)
    }
}
