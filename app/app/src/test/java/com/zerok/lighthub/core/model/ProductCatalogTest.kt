package com.zerok.lighthub.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
}
