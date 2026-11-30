package com.zerok.lighthub.mesh

import com.zerok.lighthub.core.model.Brand

/** Supplies the SIG Mesh credentials for a brand's network (imported from the vendor app). */
interface MeshCredentialsProvider {
    suspend fun network(brand: Brand): MeshNetworkConfig
}

class NoMeshCredentials : MeshCredentialsProvider {
    override suspend fun network(brand: Brand): MeshNetworkConfig =
        throw UnsupportedOperationException("尚未导入 ${brand.displayName} 的 Mesh 密钥")
}
