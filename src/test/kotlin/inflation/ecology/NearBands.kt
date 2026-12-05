package inflation.ecology

import inflation.world.Weather

/**
 * Two live bands with grown people, in different hexes within [km] as the crow flies and with a way between them by the
 * ground within [km] of going: for the tests of what bands do to each other.
 */
internal fun HexGroups.nearBands(weather: Weather, km: Float): Pair<HexGroup, HexGroup> {
    val bs = groups.liveBands().filter { it.adults > 0 }.sortedBy { it.id }
    for (a in bs) for (b in bs) {
        if (a === b) continue
        val ha = hw.placeHex[a.place]; val hb = hw.placeHex[b.place]
        if (ha == hb || hex.crowFliesKm(ha, hb) > km.toDouble()) continue
        if (findWay(a, ha, hb, weather, km) != null && findWay(b, hb, ha, weather, km) != null) return a to b
    }
    error("no two bands within $km km of each other by the ground")
}
