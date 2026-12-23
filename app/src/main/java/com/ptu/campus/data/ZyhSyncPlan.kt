package com.ptu.campus.data

/**
 * 「进入志愿汇页面时要不要打接口」的唯一判定。
 *
 * 修的是 1.9.4 的无限循环：页面用 `LaunchedEffect(vm.zyhEpoch) { vm.syncZyhIfStale() }`，
 * 而 `syncZyhIfStale()` 里**无条件** `zyhEpoch += 1` —— effect 重启后又进来一次，
 * 又加一……数据新鲜时也会对一个接口打上百次。
 *
 * 现在把「这一跳要不要同步、要不要递增 epoch」摊成一次纯计算：
 *  - 数据新鲜 [Kind.FRESH]：什么都不做，**不动 epoch**，effect 只跑这一次；
 *  - 需要打网络 [Kind.SYNC]：同步完成后由调用方递增 epoch 再渲染；
 *  - 没有可用会话 [Kind.NO_SESSION]：只把登录态刷新到界面，不打网络、不动 epoch。
 *
 * 放在 data 包里、不碰 Android，JVM 单测能直接断言循环本身不会再出现。
 */
object ZyhSyncPlan {

    /** 一次「进页面」的结论。 */
    enum class Kind {
        /** 没有凭据 / 凭据已被服务端作废：不打网络，也不递增 epoch。 */
        NO_SESSION,

        /** 有凭据且快照新鲜：不打网络，**不递增 epoch**（否则 LaunchedEffect 会重启成死循环）。 */
        FRESH,

        /** 有凭据但快照过期 / 没同步过 / 上次失败：打一次网络，完成后递增 epoch。 */
        SYNC,
    }

    /**
     * 计算这一次进页面要做的事。
     *
     * @param hasSession 本机是否有志愿汇凭据（token / at / zyzid 三件套）。
     * @param data 当前快照。
     * @param now 当前时间（毫秒），便于单测注入。
     */
    fun next(hasSession: Boolean, data: ZyhData, now: Long = System.currentTimeMillis()): Kind {
        // 没有凭据、或者服务端已经明确作废（0602 / E5000）：同步只会把「未登录」再刷一遍。
        if (!ZyhUiGate.loggedIn(hasSession, data)) return Kind.NO_SESSION
        return if (ZyhUiGate.needsSync(hasSession, data, now)) Kind.SYNC else Kind.FRESH
    }

    /** 这次结论会不会改 [com.ptu.campus.ui.AppViewModel.zyhEpoch]（会不会让 LaunchedEffect 重启）。 */
    fun bumpsEpoch(kind: Kind): Boolean = kind == Kind.SYNC

    /**
     * 同步完成之后要不要再递增一次 epoch。
     *
     * 只有「同步真的改变了快照」才递增：网络失败、快照没变时递增会让 effect 再跑一次，
     * 而 `needsSync()` 这时仍然为真（例如 `error` 非空），于是又同步 —— 又是一轮循环。
     * 失败原因由调用方直接 `note()` 提示，不必靠重启 effect 来渲染。
     */
    fun bumpsEpochAfterSync(before: ZyhData, after: ZyhData, now: Long = System.currentTimeMillis()): Boolean =
        before != after && !ZyhUiGate.needsSync(hasSession = true, data = after, now = now)
}
