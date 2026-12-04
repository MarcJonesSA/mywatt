package com.mywatt.app.engine

/**
 * Three by One at a fixed wattage, for tests: 5 min warm-up, three times [1 min at
 * [targetWatts], gated recovery], then 3 min cool-down. The app builds its sessions from
 * the [Library].
 */
fun Session.Companion.threeByOne(
    targetWatts: Int = 250,
    setting: RecoverySetting = RecoverySetting.DEFAULT,
): Session {
    val blocks = ArrayList<Block>()
    blocks += WarmUp(seconds = 300)
    repeat(3) {
        blocks += Rep(seconds = 60, targetWatts = targetWatts)
        blocks += Recovery(HrGate(setting))
    }
    blocks += CoolDown(seconds = 180)
    return Session("Three by One", blocks, setting)
}
