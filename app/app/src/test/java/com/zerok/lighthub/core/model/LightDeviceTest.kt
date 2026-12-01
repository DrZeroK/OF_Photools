package com.zerok.lighthub.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `LightDevice.canOpenControl` 的防回归用例。
 *
 * 2026-12-01 真机验证发现：DeviceCard 早期把「address 为空」直接判成
 * 「没地址的 GCSync 预设」，导致 LTF MODE2 设备（address=""、只有 CH/Gr）
 * 点卡片只触发 connect、永远进不了控制页。判定已收敛到模型层，这里锁死三种设备。
 */
class LightDeviceTest {

    private fun device(
        address: String = "",
        lydAddress: LydAddress? = null,
    ) = LightDevice(
        id = "test",
        name = "test",
        brand = Brand.LTF,
        address = address,
        capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT),
        lydAddress = lydAddress,
    )

    @Test
    fun mode2DeviceWithoutBleAddressCanOpenControl() {
        assertTrue(device(lydAddress = LydAddress(7, 'C')).canOpenControl)
    }

    @Test
    fun gattDeviceWithBleAddressCanOpenControl() {
        assertTrue(device(address = "AA:BB:CC:DD:EE:FF").canOpenControl)
    }

    @Test
    fun presetWithoutAnyAddressCannotOpenControl() {
        assertFalse(device().canOpenControl)
    }

    // ---- hasStateFeedback：会不会回传状态 ----

    private fun gcsync() = device().copy(brand = Brand.GCSYNC, address = "497001020304")

    @Test
    fun gcsyncHasNoStateFeedback() {
        // 影器是纯单向广播，灯断电了 App 也收不到任何回调，不能显示在线状态。
        assertFalse(gcsync().hasStateFeedback)
    }

    @Test
    fun mode2BroadcastHasNoStateFeedback() {
        // LTF MODE2 同样是 iBeacon 单向遥控，connect() 只是把广播器准备好。
        assertFalse(device(lydAddress = LydAddress(7, 'C')).hasStateFeedback)
    }

    @Test
    fun gattConnectedBrandsReportState() {
        assertTrue(device(address = "AA:BB:CC:DD:EE:FF").hasStateFeedback)
        assertTrue(device().copy(brand = Brand.NANLINK, meshAddress = 0x0001).hasStateFeedback)
    }
}
