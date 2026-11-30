package com.zerok.lighthub.core.driver

import android.content.Context
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.driver.gcsync.GcsyncDriver
import com.zerok.lighthub.driver.godox.GodoxMeshDriver
import com.zerok.lighthub.driver.ltf.LtfDriver
import com.zerok.lighthub.driver.nanlink.NanlinkMeshDriver
import com.zerok.lighthub.driver.sidus.SidusMeshDriver
import com.zerok.lighthub.driver.sjty.SjtyDriver
import com.zerok.lighthub.mesh.MeshCredentialsProvider
import com.zerok.lighthub.mesh.MeshTransport

class DriverFactory(
    private val context: Context,
    private val meshTransport: MeshTransport,
    private val meshCredentials: MeshCredentialsProvider,
) {
    fun create(device: LightDevice): LightDriver = when (device.brand) {
        Brand.GCSYNC -> GcsyncDriver(context, device)
        Brand.SJTY -> SjtyDriver(context, device)
        Brand.LTF -> LtfDriver(context, device)
        Brand.GODOX -> GodoxMeshDriver(device, meshTransport, meshCredentials)
        Brand.NANLINK -> NanlinkMeshDriver(context, device)
        Brand.AMARAN -> SidusMeshDriver(device, meshTransport, meshCredentials)
    }
}
