package com.zerok.lighthub.core.model

/**
 * 内置精选包（对应设计文档 §5.3 的 A 层）。
 *
 * v1 用代码内置的示范数据：纯本地、不联网、不需要 assets 解析与打包资源，
 * 也让「收录/去重」逻辑可以直接在 JVM 单测里跑。后续换成 assets 下的 seed JSON 时
 * 只需替换 [seed] 的实现，`PlaceCollection` 的 JSON 结构已经预留好。
 *
 * 注意这些点是**模板**：坐标是示意值，拍摄档案（时段/朝向/标签）才是合集的价值，
 * 不承诺现实中的可进入性或版权状态。收录前先进「待规划」，由用户自己核对。
 */
object CollectionCatalog {

    private fun spot(
        id: String,
        name: String,
        kind: SpotKind,
        lat: Double,
        lng: Double,
        icon: String,
        bestTime: String,
        facing: Int,
        tags: List<String>,
        note: String = "",
    ) = Spot(
        id = id,
        name = name,
        kind = kind,
        icon = icon,
        lat = lat,
        lng = lng,
        address = "",
        source = SpotSource.CURATED,
        tags = tags,
        bestTime = bestTime,
        facing = facing,
        note = note,
        updatedAt = 0L,
    )

    /** 每次返回全新的不可变快照，避免调用方拿到可共享的可变引用。 */
    fun seed(): List<PlaceCollection> = listOf(
        PlaceCollection(
            id = "seed-bj-sunset",
            name = "北京 · 日落机位",
            city = "北京",
            description = "朝西的开阔面，日落前 40 分钟到位最稳。收录后可改成自己的备注。",
            cover = "🌅",
            visibility = CollectionVisibility.PRIVATE,
            source = CollectionSource.SEED,
            updatedAt = 0L,
            places = listOf(
                spot(
                    "seed-bj-sunset-1", "西郊水库观景台", SpotKind.PARK,
                    39.9520, 116.2560, "🌅", "日落前", 270,
                    listOf("开阔水面", "逆光"), "落日在正前方，带渐变灰压高光。",
                ),
                spot(
                    "seed-bj-sunset-2", "旧厂区西侧天台", SpotKind.RUIN,
                    39.9180, 116.4720, "🏚️", "日落前", 260,
                    listOf("天台", "需报备"), "进园区要登记，三脚架可用。",
                ),
                spot(
                    "seed-bj-sunset-3", "滨河步道东段", SpotKind.CITY,
                    39.8870, 116.5580, "🌉", "蓝调", 300,
                    listOf("长曝", "桥"), "蓝调时刻桥灯先亮，比日落更好拍。",
                ),
                spot(
                    "seed-bj-sunset-4", "北苑高架观景点", SpotKind.NIGHT,
                    39.9980, 116.4020, "🌃", "蓝调", 200,
                    listOf("车轨", "机位窄"), "护栏空隙有限，早点占位。",
                ),
            ),
        ),
        PlaceCollection(
            id = "seed-sh-night",
            name = "上海 · 城市夜景",
            city = "上海",
            description = "三个不同朝向的夜景点，适合练蓝调到夜间的曝光过渡。",
            cover = "🌃",
            visibility = CollectionVisibility.PRIVATE,
            source = CollectionSource.SEED,
            updatedAt = 0L,
            places = listOf(
                spot(
                    "seed-sh-night-1", "外滩观景平台", SpotKind.CITY,
                    31.2400, 121.4900, "🌃", "蓝调", 90,
                    listOf("天际线", "三脚架"), "蓝调只有十几分钟，先构图后等灯。",
                ),
                spot(
                    "seed-sh-night-2", "苏州河东段桥头", SpotKind.NIGHT,
                    31.2480, 121.4680, "🌉", "夜间", 180,
                    listOf("倒影", "长曝"), "风小的时候水面才平。",
                ),
                spot(
                    "seed-sh-night-3", "老码头仓库区", SpotKind.RUIN,
                    31.2180, 121.5050, "🏚️", "日落前", 240,
                    listOf("墙面", "侧光"), "下午侧光打在砖墙上，夜里没灯。",
                ),
            ),
        ),
    )
}
