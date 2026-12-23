package com.ptu.campus.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ptu.campus.net.LibBusySlot
import com.ptu.campus.net.LibDictItem
import com.ptu.campus.net.LibPage
import com.ptu.campus.net.LibReserve
import com.ptu.campus.net.LibRoom
import com.ptu.campus.net.LibRule
import com.ptu.campus.net.LibRules
import com.ptu.campus.net.LibSession
import com.ptu.campus.net.LibSessionDecision
import com.ptu.campus.net.LibSessionGeneration
import com.ptu.campus.net.LibSlotPlanner
import com.ptu.campus.net.LibSpace
import com.ptu.campus.net.LibtopClient
import com.ptu.campus.net.LibtopClock
import com.ptu.campus.net.LibtopResult
import com.ptu.campus.net.LibtopSessionCodec
import com.ptu.campus.net.LibUser
import com.ptu.campus.net.OpacClient
import java.time.LocalDate

/**
 * 图书馆面板的瞬时状态（不落盘；只有加密后的会话 token 存在独立首选项）。
 * 预约/取消均以服务端返回为准，界面不伪造成功。
 */
data class LibraryUiState(
    /** 0 馆藏检索 / 1 空间预约 / 2 我的预约。 */
    val tab: Int = 0,
    /** 本机是否有保存的登录 token。 */
    val loggedIn: Boolean = false,
    val user: LibUser = LibUser(id = ""),
    /** 空间类型列表（静音舱/研讨室/朗读亭）。 */
    val spaces: List<LibSpace> = emptyList(),
    val spacesLoading: Boolean = false,
    val spacesError: String = "",
    /** 当前打开的空间；null 表示还在选空间类型。 */
    val selectedSpaceId: String? = null,
    val rooms: List<LibRoom> = emptyList(),
    val roomsLoading: Boolean = false,
    val roomsError: String = "",
    val roomsTotal: Int = 0,
    val roomsPage: Int = 0,
    val roomsFinished: Boolean = false,
    /** 当前关键词（已提交的，不是输入框里的草稿）。 */
    val roomsQuery: String = "",
    /** 我的预约列表。 */
    val reserves: List<LibReserve> = emptyList(),
    val reservesLoading: Boolean = false,
    val reservesError: String = "",
    val reservesTotal: Int = 0,
    val reservesPage: Int = 0,
    val reservesFinished: Boolean = false,
    /** handling_status：1 等待审核 2 审核通过 3 审核不通过 4 取消 5 审核超时。 */
    val statusLabels: Map<String, String> = emptyMap(),
    val campusLabels: Map<String, String> = emptyMap(),
    /** 当前正在查看占用情况的房间与日期。 */
    val busyRoomId: String = "",
    val busyDate: String = "",
    val busy: List<LibBusySlot> = emptyList(),
    val busyLoading: Boolean = false,
    val busyError: String = "",
    /** 正在提交预约 / 取消的预约 id（防重复点击）。 */
    val submitting: Boolean = false,
    val cancellingId: String = "",
    /** 最近一次操作结果（成功提示），界面显示一次后清除。 */
    val notice: String = "",
)

/** 馆藏检索面板状态。 */
data class OpacUiState(
    val query: String = "",
    val items: List<OpacClient.Book> = emptyList(),
    val total: Int = 0,
    val page: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String = "",
    /** 是否已执行过至少一次检索（用于区分初始空态和「无结果」）。 */
    val searched: Boolean = false,
    val finished: Boolean = false,
)

/** 图书馆相关动作：统一处理后台线程、错误和 401。状态不落盘，仅挂在进程内。 */
class LibraryController(private val app: Application, private val scope: CoroutineScope) {

    var library by mutableStateOf(LibraryUiState())
        private set
    var opac by mutableStateOf(OpacUiState())
        private set

    private var opacJob: Job? = null
    private var busyJob: Job? = null
    private var spacesJob: Job? = null

    /**
     * 会话代次：退出登录、换票成功、重新登录都要换代。
     *
     * 在途请求回来时带着「自己是哪一代发出去的」，代次对不上就整体作废——
     * 这既挡住「退出登录后迟到的 401 把会话复活」，也挡住旧令牌的成功响应覆盖新会话。
     */
    private val generations = LibSessionGeneration.Counter()

    /** 当前有效的会话身份（token + 代次）。 */
    @Volatile
    private var session: LibSessionGeneration.SessionToken = LibSessionGeneration.SessionToken("", 0L)

    /** 正在续期的令牌：并发请求同时 401 时只续一次，避免重复换票把新令牌覆盖掉。 */
    @Volatile
    private var renewingFor: String = ""

    /** 一次会话校验/续期正在进行（[refreshSession] 幂等用）。 */
    @Volatile
    private var verifying = false

    /** 同一 token 的并行 401 只记一次 strike（空间 + 预约同时 401 是常态）。 */
    private val unauthorized = LibSessionGeneration.UnauthorizedTracker()

    init {
        // 启动时恢复完整会话（token + 用户 id/身份 + 校验时间），不自动打网络；
        // 首次进入页面时再按「距离上次校验多久」决定要不要真的问一次服务端。
        val session = LibtopClient.restoreSession(app)
        if (session != null && session.token.isNotBlank()) {
            library = library.copy(loggedIn = true, user = session.user)
            this.session = LibSessionGeneration.SessionToken(session.token, generations.next())
        }
    }

    /** 与 ViewModel 同步销毁：页面关闭后不再接收会话校验 / 检索 / 预约列表的迟到结果。 */
    fun onCleared() {
        opacJob?.cancel()
        busyJob?.cancel()
        spacesJob?.cancel()
        generations.next()
        session = LibSessionGeneration.SessionToken("", generations.current())
    }

    /**
     * 这个 token 的回调还有没有资格改动当前会话。
     *
     * 条件有三个：代次没变、token 还是当前那个、本机仍登录着。
     * 退出登录后代次会变、本机 token 为空，迟到的 401 一律 false。
     */
    private fun isCurrent(token: String, generation: Long): Boolean {
        if (!library.loggedIn && LibtopClient.token(app).isBlank()) return false
        return LibSessionGeneration.isCurrent(session, token, generation)
    }

    /** 换一份会话：更新代次、清空「同批次 401」判定与续期闸门。 */
    private fun adopt(sessionToken: LibSessionGeneration.SessionToken) {
        this.session = sessionToken
        unauthorized.reset()
        renewingFor = ""
    }

    // ---------------- 登录态 ----------------

    /**
     * 登录页拿到 token 后调用：先换取用户信息并保存，再预取空间列表。
     * 返回空串表示成功；否则返回错误文案。
     *
     * [known] 是登录页已经拿到的那份会话（换票接口的完整返回）；带上它可以先把
     * 用户 id/身份落盘再去校验，即使随后 `/auth/info` 抖动，本机也已经是可用的登录态。
     */
    suspend fun adoptToken(rawToken: String, known: LibSession? = null): String {
        val token = rawToken.trim()
        if (!token.startsWith("Bearer ") || token.length < 16) return "未获取到有效的图书馆登录凭证，请重试"
        // 换票接口本身就是权威应答：先落盘，避免紧接着的校验失败把这枚新 token 扔掉。
        if (known != null && known.token == token) LibtopClient.saveSession(app, known)
        // 新 token 落地就换代：换票之前发出去的在途请求（旧 token）回来也不能再改状态。
        generations.next()
        adopt(LibSessionGeneration.SessionToken(token, generations.current()))
        val generation = generations.current()
        val client = LibtopClient(token = token)
        return when (val r = withContext(Dispatchers.IO) { client.authInfo() }) {
            is LibtopResult.Err -> {
                // 换票刚成功、结构化身份也在：这次 401 多半是网关抖动，不能把刚登录的用户又踢出去。
                if (r.unauthorized && known != null && known.token == token) {
                    library = library.copy(loggedIn = true, user = known.user, spacesError = "", tab = 1)
                    loadSpacesInternal()
                    ""
                } else {
                    r.message
                }
            }
            is LibtopResult.Ok -> {
                // 期间用户可能已经退出或又换了一次票：旧结果不写盘、不改界面。
                if (!isCurrent(token, generation)) return ""
                LibtopClient.saveSession(app, r.value)
                library = library.copy(loggedIn = true, user = r.value.user, spacesError = "", tab = 1)
                loadSpacesInternal()
                ""
            }
        }
    }

    /**
     * 进入页面时校验会话；未登录直接返回。
     *
     * 幂等且便宜：只有「超过 N 分钟没校验过」或「刚被判失效过一次」才真的打网络，
     * 其余情况直接用本机会话渲染。之前每次进页面都无条件 `/auth/info`，
     * 把一次网关抖动放大成一次强制重新登录。
     */
    fun refreshSession() {
        val stored = LibtopClient.storedSession(app)
        if (stored == null || !LibtopSessionCodec.looksUsable(stored.token)) {
            // 密文损坏（读不出来）时**不清**：可能只是 Keystore 暂时不可用。
            val unreadable = LibtopClient.loadStored(app) == LibtopSessionCodec.UNREADABLE
            library = if (unreadable) {
                library.copy(loggedIn = true, spacesError = "本机登录凭证暂时读取失败，请稍后重试")
            } else {
                library.copy(loggedIn = false, user = LibUser(id = ""))
            }
            return
        }
        if (session.token != stored.token) {
            // 冷启动恢复 / 本机换过令牌：同步代次，之后所有回调都按新代次判定。
            adopt(LibSessionGeneration.SessionToken(stored.token, generations.next()))
        }
        library = library.copy(loggedIn = true, user = stored.toSession().user)
        val nowMs = System.currentTimeMillis()
        if (!LibtopSessionCodec.dueForVerify(stored, nowMs)) {
            // 最近刚校验过：不再打网络，直接刷新列表（失败也不会清凭证）。
            loadSpacesInternal()
            loadReservesInternal(reset = true)
            return
        }
        if (verifying) return
        verifying = true
        val token = stored.token
        val generation = session.generation
        scope.launch {
            try {
                val outcome = runCatching {
                    withContext(Dispatchers.IO) { verifyAndHeal(token, generation) }
                }.getOrElse { LibtopResult.Err("网络请求失败：${it.message ?: it.javaClass.simpleName}") }
                // 期间退出登录 / 又换了一次票：这次校验的结果已经不属于当前会话。
                if (!isCurrent(token, generation)) return@launch
                when (outcome) {
                    is LibtopResult.Ok -> {
                        LibtopClient.markVerified(app, outcome.value)
                        library = library.copy(loggedIn = true, user = outcome.value.user, spacesError = "")
                        loadSpacesInternal()
                        loadReservesInternal(reset = true)
                    }
                    is LibtopResult.Err -> {
                        if (outcome.unauthorized) {
                            // 续期也失败了：这一次不清凭证，只把界面切到登录卡片并保留令牌，
                            // 让下一次进入页面（或换票成功）还能继续用。
                            val decision = withContext(Dispatchers.IO) {
                                LibtopClient.recordVerdict(
                                    app,
                                    LibtopSessionCodec.Verdict.UNAUTHORIZED,
                                    expectedToken = token,
                                )
                            }
                            if (!isCurrent(token, generation)) return@launch
                            if (decision is LibSessionDecision.Drop) {
                                library = LibraryUiState(spacesError = "登录已过期，请重新登录")
                                clearLocalSession()
                            } else {
                                library = library.copy(loggedIn = true, spacesError = "图书馆会话需要重新校验，请稍后重试或重新登录")
                            }
                        } else {
                            // 网络失败：绝不退出登录，只把错误显示出来。
                            library = library.copy(loggedIn = true, spacesError = outcome.message)
                        }
                    }
                }
            } finally {
                verifying = false
            }
        }
    }

    /**
     * 校验一次令牌；401 时先尝试用网页 Cookie 无感续期，续期成功就当作有效。
     *
     * 图书馆的 Bearer 会滚动失效，但 CAS 网页会话（`CookieManager`）还在，
     * 能从站点再拿回一个 ticket 就能换一段新 Bearer——用户完全感觉不到。
     * Cookie 续期本身也要打网络，所以只在 401 之后才做，不增加正常路径的延迟。
     */
    private fun verifyAndHeal(token: String, generation: Long): LibtopResult<LibSession> {
        val client = LibtopClient(token = token)
        val r = client.authInfo()
        if (!(r is LibtopResult.Err && r.unauthorized)) return r
        val renewed = renewWithCookie(token, generation) ?: return r
        return LibtopResult.Ok(renewed)
    }

    /**
     * 用 `CookieManager` 里的网页登录态换一段新令牌并落盘；拿不到返回 null。
     *
     * 只读 Cookie、不发账号密码：WebView / 原生登录成功一次后 CAS Cookie 会长期保留，
     * 这正是「长期保活」能成立的前提。失败原因不做静默处理——调用方会给出中文提示。
     *
     * [generation] / [staleToken] 是发出的那一刻的会话身份：退出登录（代次变了）之后
     * 绝不拿 Cookie 去换票，否则用户刚点完退出又被自动登回去。
     */
    private fun renewWithCookie(staleToken: String, generation: Long): LibSession? {
        if (staleToken.isBlank()) return null
        if (!isCurrent(staleToken, generation)) return null
        if (cookieHeader().isBlank()) return null
        if (renewingFor == staleToken) return null
        renewingFor = staleToken
        return try {
            val r = LibtopClient().renewWithCookie(cookieHeader())
            // 换票期间用户可能已经退出 / 换了账号：结果一律丢弃，不写盘也不改界面。
            if (!isCurrent(staleToken, generation)) return null
            val session = (r as? LibtopResult.Ok)?.value ?: return null
            if (session.token.isBlank()) return null
            LibtopClient.saveRenewed(app, session)
            // 新令牌 = 新代次：续期之前发出去的在途请求回来也不能再改状态。
            adopt(LibSessionGeneration.SessionToken(session.token, generations.next()))
            library = library.copy(loggedIn = true, user = session.user, spacesError = "")
            session
        } catch (e: Exception) {
            null
        } finally {
            renewingFor = ""
        }
    }

    /** 图书馆站点的网页 Cookie（CAS 会话）。读不到返回空串，调用方按「没有网页登录态」处理。 */
    private fun cookieHeader(): String = runCatching {
        android.webkit.CookieManager.getInstance()
            .getCookie(LibtopClient.BASE)
            .orEmpty()
            .trim()
    }.getOrDefault("")

    fun logout() {
        // 先换代再清盘：这一刻起，所有在途请求（包括随后的 401）都已被判为过期回调。
        generations.next()
        adopt(LibSessionGeneration.SessionToken("", generations.current()))
        verifying = false
        LibtopClient.clearSession(app)
        library = LibraryUiState()
        lastNotice = "已退出图书馆登录"
    }

    /** 会话被判定失效时同步本机的代次状态（凭证由调用方按判定结果清除）。 */
    private fun clearLocalSession() {
        generations.next()
        adopt(LibSessionGeneration.SessionToken("", generations.current()))
    }

    /**
     * 接口返回 401 时的统一出口：先记一次「失效判定」，只有连续两次明确 401 才清凭证。
     *
     * 以前任何一处 401 都直接 `clearSession()`，于是
     *  - 冷启动时 `/auth/info` 偶发 401 → 凭证消失；
     *  - 进「我的预约」时旧令牌 401 → 凭证消失；
     *  - 提交/取消预约时网关抖动 → 凭证消失。
     * 三种都是「用户什么都没做错，却要重新登录」。网络错误从不走这里。
     *
     * 1.9.4 的修正：
     *  - 空间和预约并行 401 是**同一次**网关抖动：同一 token 在极短窗口内的第二个 401 不再加 strike
     *    （[LibSessionGeneration.UnauthorizedTracker]）；
     *  - 退出登录后迟到的 401 不能续期、不能记账（代次/令牌校验），否则会「复活」刚退出的会话；
     *  - 无论续期成功、保留还是一次 Drop，**所有 401 出口都先把对应的 loading / cancelling 状态收掉**，
     *    否则页面会一直转圈。
     *
     * 顺带尝试一次 Cookie 续期：能续上就继续用，界面不闪。
     */
    private fun expireSession(token: String, generation: Long) {
        // 迟到的旧令牌 401：只收掉自己那一路的 loading，不碰会话。
        if (!isCurrent(token, generation)) {
            clearAllLoading()
            return
        }
        clearAllLoading()
        scope.launch {
            val healed = try {
                withContext(Dispatchers.IO) { renewWithCookie(token, generation) }
            } catch (e: Exception) {
                null
            }
            if (!isCurrent(token, generation)) return@launch
            if (healed != null) {
                library = library.copy(loggedIn = true, user = healed.user, spacesError = "")
                lastNotice = "图书馆登录已自动续期"
                loadSpacesInternal()
                loadReservesInternal(reset = true)
                return@launch
            }
            // 同一批并行请求的第二个 401 不再计数：它就是同一次网关抖动的回声。
            if (!unauthorized.shouldCount(token, generation, System.currentTimeMillis())) return@launch
            val decision = try {
                withContext(Dispatchers.IO) {
                    LibtopClient.recordVerdict(
                        app,
                        LibtopSessionCodec.Verdict.UNAUTHORIZED,
                        expectedToken = token,
                    )
                }
            } catch (e: Exception) {
                null
            }
            if (!isCurrent(token, generation)) return@launch
            when (decision) {
                is LibSessionDecision.Drop -> {
                    clearLocalSession()
                    library = LibraryUiState(spacesError = "登录已过期，请重新登录")
                }
                is LibSessionDecision.Keep -> {
                    // 只保留一次「可能是网络抖动」的判断：令牌留着，下次重试。
                    library = library.copy(
                        loggedIn = true,
                        spacesError = "图书馆登录状态暂时无法确认，请稍后重试",
                        spacesLoading = false,
                        roomsLoading = false,
                        reservesLoading = false,
                        busyLoading = false,
                        cancellingId = "",
                        submitting = false,
                    )
                }
                // 判定过程中的会话已换（退出/续期）：什么都不做。
                null -> Unit
            }
        }
    }

    /** 所有 401 路径共用的收尾：任何一条加载/取消状态都不能永久挂住（转圈）。 */
    private fun clearAllLoading() {
        library = library.copy(
            spacesLoading = false,
            roomsLoading = false,
            reservesLoading = false,
            busyLoading = false,
            cancellingId = "",
            submitting = false,
        )
    }

    // ---------------- 空间 / 房间 ----------------

    fun loadSpaces() {
        if (library.spacesLoading) return
        loadSpacesInternal()
    }

    private fun loadSpacesInternal() {
        spacesJob?.cancel()
        library = library.copy(spacesLoading = true, spacesError = "")
        val generation = session.generation
        spacesJob = scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(spacesLoading = false, loggedIn = false)
                return@launch
            }
            val token = client.token()
            val r = runCatching { withContext(Dispatchers.IO) { client.spaces() } }
                .getOrElse { LibtopResult.Err("网络请求失败：${it.message ?: it.javaClass.simpleName}") }
            // 期间换了会话（退出/换票/续期）：这份结果已经没有意义。
            if (!isCurrent(token, generation)) {
                library = library.copy(spacesLoading = false)
                return@launch
            }
            when (r) {
                is LibtopResult.Err -> {
                    // 401 也要先把 loading 收掉，否则 401 之后页面永久转圈。
                    library = library.copy(spacesLoading = false)
                    if (r.unauthorized) expireSession(token, generation)
                    else library = library.copy(spacesError = r.message)
                }
                is LibtopResult.Ok -> {
                    val spaceId = library.selectedSpaceId
                    val stillThere = spaceId == null || r.value.any { it.id == spaceId }
                    library = library.copy(
                        spacesLoading = false, spaces = r.value, spacesError = "",
                        selectedSpaceId = if (stillThere) spaceId else null,
                    )
                    if (!stillThere) library = library.copy(rooms = emptyList(), roomsFinished = false)
                }
            }
        }
    }

    /** 打开某个空间类型，并加载其第一页房间。 */
    fun openSpace(spaceId: String) {
        library = library.copy(
            selectedSpaceId = spaceId, rooms = emptyList(), roomsError = "", roomsQuery = "",
            roomsPage = 0, roomsFinished = false, roomsTotal = 0,
        )
        loadRoomsInternal(reset = true)
    }

    /** 从房间列表返回空间类型列表。 */
    fun closeSpace() {
        library = library.copy(selectedSpaceId = null, rooms = emptyList(), roomsError = "", roomsQuery = "", roomsPage = 0, roomsFinished = false, roomsTotal = 0)
    }

    /** 搜索房间（服务端 criteria.name 模糊匹配）；空串等于列出全部。 */
    fun searchRooms(query: String) {
        if (library.selectedSpaceId == null) return
        val q = query.trim()
        library = library.copy(roomsQuery = q, rooms = emptyList(), roomsError = "", roomsPage = 0, roomsFinished = false, roomsTotal = 0)
        loadRoomsInternal(reset = true)
    }

    fun retryRooms() {
        if (library.rooms.isEmpty()) {
            library = library.copy(roomsPage = 0, roomsFinished = false)
            loadRoomsInternal(reset = true)
        } else {
            loadMoreRooms()
        }
    }

    fun loadMoreRooms() {
        if (library.roomsLoading || library.roomsFinished || library.selectedSpaceId == null) return
        loadRoomsInternal(reset = false)
    }

    private fun loadRoomsInternal(reset: Boolean) {
        val spaceId = library.selectedSpaceId ?: return
        if (!reset && library.roomsLoading) return
        val nextPage = if (reset) 0 else library.roomsPage + 1
        val query = library.roomsQuery
        library = library.copy(roomsLoading = true, roomsError = "")
        val generation = session.generation
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(roomsLoading = false, loggedIn = false)
                return@launch
            }
            val token = client.token()
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    client.rooms(icId = spaceId, page = nextPage, size = ROOM_PAGE_SIZE, name = query)
                }
            }.getOrElse { LibtopResult.Err("网络请求失败：${it.message ?: it.javaClass.simpleName}") }
            if (!isCurrent(token, generation)) {
                library = library.copy(roomsLoading = false)
                return@launch
            }
            when (r) {
                is LibtopResult.Err -> {
                    library = library.copy(roomsLoading = false)
                    if (r.unauthorized) expireSession(token, generation)
                    else library = library.copy(roomsError = r.message)
                }
                is LibtopResult.Ok -> {
                    // 期间用户可能已切换空间或改了关键词：丢弃过期响应。
                    if (library.selectedSpaceId != spaceId || library.roomsQuery != query) return@launch
                    val merged = if (reset) r.value.items else (library.rooms + r.value.items).distinctBy { it.id }
                    val total = r.value.total
                    library = library.copy(
                        roomsLoading = false, rooms = merged, roomsError = "", roomsTotal = total, roomsPage = nextPage,
                        roomsFinished = r.value.items.isEmpty() || merged.size >= total,
                    )
                }
            }
        }
    }

    // ---------------- 我的预约 ----------------

    fun loadReserves(reset: Boolean = true) {
        if (!library.loggedIn) return
        if (!reset && (library.reservesLoading || library.reservesFinished)) return
        loadReservesInternal(reset)
    }

    private fun loadReservesInternal(reset: Boolean) {
        val nextPage = if (reset) 0 else library.reservesPage + 1
        library = library.copy(reservesLoading = true, reservesError = "")
        val generation = session.generation
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(reservesLoading = false, loggedIn = false)
                return@launch
            }
            val token = client.token()
            if (library.statusLabels.isEmpty()) {
                when (val d = callQuietly { client.dict("handling_status") }) {
                    is LibtopResult.Ok -> if (d.value.isNotEmpty()) library = library.copy(statusLabels = d.value)
                    is LibtopResult.Err -> Unit
                }
            }
            if (library.campusLabels.isEmpty()) {
                when (val d = callQuietly { client.dict("campus") }) {
                    is LibtopResult.Ok -> if (d.value.isNotEmpty()) library = library.copy(campusLabels = d.value)
                    is LibtopResult.Err -> Unit
                }
            }
            if (!isCurrent(token, generation)) {
                library = library.copy(reservesLoading = false)
                return@launch
            }
            val r = callQuietly { client.reserves(page = nextPage, size = RESERVE_PAGE_SIZE) }
            if (!isCurrent(token, generation)) {
                library = library.copy(reservesLoading = false)
                return@launch
            }
            when (r) {
                is LibtopResult.Err -> {
                    library = library.copy(reservesLoading = false, reservesError = "")
                    if (r.unauthorized) expireSession(token, generation)
                    else library = library.copy(reservesError = r.message)
                }
                is LibtopResult.Ok -> {
                    val merged = if (reset) r.value.items else (library.reserves + r.value.items).distinctBy { it.id }
                    library = library.copy(
                        reservesLoading = false, reserves = merged, reservesError = "", reservesTotal = r.value.total,
                        reservesPage = nextPage,
                        reservesFinished = r.value.items.isEmpty() || merged.size >= r.value.total,
                    )
                }
            }
        }
    }

    /** 网络调用一律包一层：任何异常都变成 [LibtopResult.Err]，绝不让协程把异常抛到 App。 */
    private suspend fun <T> callQuietly(block: suspend () -> LibtopResult<T>): LibtopResult<T> =
        try {
            block()
        } catch (e: Exception) {
            LibtopResult.Err("网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }

    fun loadMoreReserves() {
        if (library.reservesLoading || library.reservesFinished) return
        loadReservesInternal(reset = false)
    }

    /** 取消预约；成功后刷新列表。 */
    fun cancelReserve(reserveId: String) {
        if (library.cancellingId.isNotBlank()) return
        val target = library.reserves.firstOrNull { it.id == reserveId } ?: return
        library = library.copy(cancellingId = reserveId, reservesError = "")
        val generation = session.generation
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(cancellingId = "", loggedIn = false)
                return@launch
            }
            val token = client.token()
            val r = callQuietly { client.cancelReserve(target) }
            if (!isCurrent(token, generation)) {
                library = library.copy(cancellingId = "")
                return@launch
            }
            when (r) {
                is LibtopResult.Err -> {
                    // 401 分支也必须把 cancellingId 收掉：否则「取消中」按钮永远转圈。
                    library = library.copy(cancellingId = "")
                    if (r.unauthorized) expireSession(token, generation)
                    else library = library.copy(reservesError = r.message)
                }
                is LibtopResult.Ok -> {
                    library = library.copy(cancellingId = "", notice = r.value.ifBlank { "已取消预约" })
                    loadReservesInternal(reset = true)
                }
            }
        }
    }

    // ---------------- 占用时段 / 提交 ----------------

    /** 查询某房间某天的已占用时段（与前端 findAllByTimeRange 一致）。 */
    fun loadBusy(room: LibRoom, date: LocalDate) {
        val key = date.toString()
        busyJob?.cancel()
        library = library.copy(busyRoomId = room.id, busyDate = key, busy = emptyList(), busyError = "", busyLoading = true)
        val generation = session.generation
        busyJob = scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(busyLoading = false, loggedIn = false)
                return@launch
            }
            val token = client.token()
            val spaceName = library.spaces.firstOrNull { it.id == room.icId }?.name ?: room.icName
            val r = callQuietly { client.busySlots(spaceName, room.name, date) }
            if (!isCurrent(token, generation)) {
                library = library.copy(busyLoading = false)
                return@launch
            }
            when (r) {
                is LibtopResult.Err -> {
                    if (library.busyRoomId != room.id || library.busyDate != key) return@launch
                    // 401 也要先收掉 busyLoading，再走会话判定。
                    library = library.copy(busyLoading = false)
                    if (r.unauthorized) expireSession(token, generation)
                    else library = library.copy(busyError = r.message)
                }
                is LibtopResult.Ok -> {
                    if (library.busyRoomId != room.id || library.busyDate != key) return@launch
                    library = library.copy(busyLoading = false, busy = r.value, busyError = "")
                }
            }
        }
    }

    /**
     * 提交预约。先按当前用户身份选规则并本地校验，再调接口；结果通过 [onDone] 回传（null=成功，非空=错误原因）。
     * onDone 在主线程调用。
     */
    fun reserve(room: LibRoom, space: LibSpace?, date: LocalDate, startMinutes: Int, endMinutes: Int, onDone: (String?) -> Unit) {
        if (library.submitting) return
        val rule = LibRules.forUser(space?.rules?.ifEmpty { null } ?: room.rules, library.user.identCode)
        if (rule == null) {
            onDone("未找到适用的预约规则")
            return
        }
        val now = LibtopClock.now()
        val today = now.toLocalDate()
        val err = LibSlotPlanner.validate(rule, date, startMinutes, endMinutes, today, now.hour * 60 + now.minute)
        if (err != null) {
            onDone(err)
            return
        }
        if (library.user.id.isBlank()) {
            onDone("登录信息不完整，请重新登录")
            return
        }
        if (LibSlotPlanner.overlaps(library.busy, date, startMinutes, endMinutes)) {
            onDone("所选时段已被占用，请换个时间")
            return
        }
        library = library.copy(submitting = true, notice = "")
        val generation = session.generation
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(submitting = false, loggedIn = false)
                onDone("登录已失效，请重新登录")
                return@launch
            }
            val token = client.token()
            val r = callQuietly { client.createReserve(room.id, library.user.id, date, startMinutes, endMinutes) }
            if (!isCurrent(token, generation)) {
                library = library.copy(submitting = false)
                onDone("登录状态已变化，请重试")
                return@launch
            }
            when (r) {
                is LibtopResult.Err -> {
                    library = library.copy(submitting = false)
                    if (r.unauthorized) expireSession(token, generation)
                    onDone(r.message)
                }
                is LibtopResult.Ok -> {
                    library = library.copy(submitting = false, notice = "预约已提交，等待审核", tab = 2)
                    onDone(null)
                    loadReservesInternal(reset = true)
                }
            }
        }
    }

    fun consumeNotice() {
        library = library.copy(notice = "")
    }

    /** 切换标签；进入「我的预约」时刷新一次列表。 */
    fun selectTab(index: Int) {
        library = library.copy(tab = index)
        if (index == 2 && library.loggedIn && !library.reservesLoading) loadReservesInternal(reset = true)
    }

    // ---------------- 馆藏检索 ----------------

    /** 新的检索：清空旧结果，从第 1 页开始。 */
    fun search(keyword: String) {
        val q = keyword.trim()
        if (q.isBlank()) {
            opac = opac.copy(error = "请输入检索词", query = "")
            return
        }
        opacJob?.cancel()
        opac = opac.copy(query = q, items = emptyList(), total = 0, page = 0, loading = true, loadingMore = false, error = "", searched = true, finished = false)
        opacJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                val client = OpacClient()
                when (val r = client.search(q, page = 1, rows = OPAC_PAGE_SIZE)) {
                    is LibtopResult.Err -> r
                    is LibtopResult.Ok -> {
                        val enriched = runCatching { client.enrich(r.value.items) }.getOrDefault(r.value.items)
                        LibtopResult.Ok(OpacClient.Page(enriched, r.value.total))
                    }
                }
            }
            when (result) {
                is LibtopResult.Err -> opac = opac.copy(loading = false, error = result.message)
                is LibtopResult.Ok -> opac = opac.copy(
                    loading = false, items = result.value.items, total = result.value.total, page = 1,
                    finished = result.value.items.isEmpty() || result.value.items.size >= result.value.total,
                )
            }
        }
    }

    /** 加载下一页检索结果。 */
    fun loadMoreOpac() {
        if (opac.loading || opac.loadingMore || opac.finished || opac.query.isBlank()) return
        val next = opac.page + 1
        val q = opac.query
        opac = opac.copy(loadingMore = true, error = "")
        opacJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                val client = OpacClient()
                when (val r = client.search(q, page = next, rows = OPAC_PAGE_SIZE)) {
                    is LibtopResult.Err -> r
                    is LibtopResult.Ok -> {
                        val enriched = runCatching { client.enrich(r.value.items) }.getOrDefault(r.value.items)
                        LibtopResult.Ok(OpacClient.Page(enriched, r.value.total))
                    }
                }
            }
            when (result) {
                is LibtopResult.Err -> opac = opac.copy(loadingMore = false, error = result.message)
                is LibtopResult.Ok -> {
                    val merged = (opac.items + result.value.items).distinctBy { it.recordId }
                    opac = opac.copy(
                        loadingMore = false, items = merged, total = result.value.total, page = next,
                        finished = result.value.items.isEmpty() || merged.size >= result.value.total,
                    )
                }
            }
        }
    }

    /** 给界面 Snackbar 用的一次性提示。 */
    var lastNotice by mutableStateOf("")
        private set
    fun consumeLastNotice() { lastNotice = "" }

    companion object {
        const val ROOM_PAGE_SIZE = 20
        const val RESERVE_PAGE_SIZE = 10
        const val OPAC_PAGE_SIZE = 10
    }
}
