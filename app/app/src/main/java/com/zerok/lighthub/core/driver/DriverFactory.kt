package com.zerok.lighthub.core.driver

import android.content.Context
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.driver.gcsync.GcsyncDriver
import com.zerok.lighthub.driver.godox.GodoxMeshDriver
import com.zerok.lighthub.driver.jinbei.JinbeiMeshDriver
import com.zerok.lighthub.driver.ltf.LtfDriver
import com.zerok.lighthub.driver.lumin.LuminMeshDriver
import com.zerok.lighthub.driver.nanlink.NanlinkMeshDriver
import com.zerok.lighthub.driver.sidus.SidusMeshDriver
import com.zerok.lighthub.driver.sjty.SjtyDriver
import com.zerok.lighthub.driver.ulanzi.UlanziDriver
import com.zerok.lighthub.driver.viltrox.ViltroxMeshDriver
import com.zerok.lighthub.driver.yongnuo.YongnuoDriver
import com.zerok.lighthub.driver.zhiyun.ZhiyunDriver
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import com.zerok.lighthub.mesh.nordic.NordicVendorTransport

class DriverFactory(private val context: Context) {

    fun create(device: LightDevice): LightDriver = when (device.brand) {
        Brand.GCSYNC -> GcsyncDriver(context, device)
        Brand.SJTY -> SjtyDriver(context, device)
        Brand.LTF -> LtfDriver(context, device)
        Brand.NANLINK -> NanlinkMeshDriver(context, device)
        Brand.GODOX -> GodoxMeshDriver(
            device,
            NordicVendorTransport(context, NordicMeshStack.VendorProfile.GODOX),
        )

        Brand.AMARAN -> SidusMeshDriver(
            device,
            NordicVendorTransport(context, NordicMeshStack.VendorProfile.AMARAN),
        )

        Brand.LUMIN -> LuminMeshDriver(
            device,
            NordicVendorTransport(context, NordicMeshStack.VendorProfile.LUMIN),
        )

        Brand.JINBEI -> JinbeiMeshDriver(
            device,
            NordicVendorTransport(context, NordicMeshStack.VendorProfile.JINBEI),
        )

        Brand.VILTROX -> ViltroxMeshDriver(
            device,
            NordicVendorTransport(context, NordicMeshStack.VendorProfile.VILTROX),
        )

        Brand.ZHIYUN -> ZhiyunDriver(context, device)

        Brand.ULANZI -> UlanziDriver(context, device)
        Brand.YONGNUO -> YongnuoDriver(context, device)
    }
}
