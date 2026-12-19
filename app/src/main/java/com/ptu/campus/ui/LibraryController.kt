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
import com.ptu.campus.net.LibSlotPlanner
import com.ptu.campus.net.LibSpace
import com.ptu.campus.net.LibtopClient
import com.ptu.campus.net.LibtopClock
import com.ptu.campus.net.LibtopResult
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

    init {
        // 启动时只恢复「是否有会话 + 用户名」，不自动打网络；首次进入页面时再校验。
        val token = LibtopClient.token(app)
        if (token.isNotBlank()) {
            library = library.copy(loggedIn = true, user = LibUser(id = "", name = LibtopClient.savedUser(app)))
        }
    }

    /** 与 ViewModel 同步销毁：页面关闭后不再接收会话校验 / 检索 / 预约列表的迟到结果。 */
    fun onCleared() {
        opacJob?.cancel()
        busyJob?.cancel()
        spacesJob?.cancel()
    }

    // ---------------- 登录态 ----------------

    /**
     * 登录页拿到 token 后调用：先换取用户信息并保存，再预取空间列表。
     * 返回空串表示成功；否则返回错误文案。
     */
    suspend fun adoptToken(rawToken: String): String {
        val token = rawToken.trim()
        if (!token.startsWith("Bearer ") || token.length < 16) return "未获取到有效的图书馆登录凭证，请重试"
        val client = LibtopClient(token = token)
        return when (val r = withContext(Dispatchers.IO) { client.authInfo() }) {
            is LibtopResult.Err -> r.message
            is LibtopResult.Ok -> {
                LibtopClient.saveSession(app, r.value)
                library = library.copy(loggedIn = true, user = r.value.user, spacesError = "", tab = 1)
                loadSpacesInternal()
                ""
            }
        }
    }

    /** 进入页面时校验会话；未登录直接返回。 */
    fun refreshSession() {
        if (LibtopClient.token(app).isBlank()) {
            library = library.copy(loggedIn = false, user = LibUser(id = ""))
            return
        }
        library = library.copy(loggedIn = true)
        scope.launch {
            val client = LibtopClient.open(app) ?: run {
                library = library.copy(loggedIn = false, user = LibUser(id = ""))
                return@launch
            }
            when (val r = withContext(Dispatchers.IO) { client.authInfo() }) {
                is LibtopResult.Err -> {
                    if (r.unauthorized) expireSession()
                    else library = library.copy(spacesError = r.message)
                }
                is LibtopResult.Ok -> {
                    LibtopClient.saveSession(app, r.value)
                    library = library.copy(loggedIn = true, user = r.value.user)
                    loadSpacesInternal()
                    loadReservesInternal(reset = true)
                }
            }
        }
    }

    fun logout() {
        LibtopClient.clearSession(app)
        library = LibraryUiState()
        lastNotice = "已退出图书馆登录"
    }

    private fun expireSession() {
        LibtopClient.clearSession(app)
        library = LibraryUiState(spacesError = "登录已过期，请重新登录")
    }

    // ---------------- 空间 / 房间 ----------------

    fun loadSpaces() {
        if (library.spacesLoading) return
        loadSpacesInternal()
    }

    private fun loadSpacesInternal() {
        spacesJob?.cancel()
        library = library.copy(spacesLoading = true, spacesError = "")
        spacesJob = scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(spacesLoading = false, loggedIn = false)
                return@launch
            }
            when (val r = withContext(Dispatchers.IO) { client.spaces() }) {
                is LibtopResult.Err -> {
                    if (r.unauthorized) expireSession()
                    else library = library.copy(spacesLoading = false, spacesError = r.message)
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
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(roomsLoading = false, loggedIn = false)
                return@launch
            }
            when (val r = withContext(Dispatchers.IO) { client.rooms(icId = spaceId, page = nextPage, size = ROOM_PAGE_SIZE, name = query) }) {
                is LibtopResult.Err -> {
                    if (r.unauthorized) expireSession()
                    else library = library.copy(roomsLoading = false, roomsError = r.message)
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
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(reservesLoading = false, loggedIn = false)
                return@launch
            }
            if (library.statusLabels.isEmpty()) {
                when (val d = withContext(Dispatchers.IO) { client.dict("handling_status") }) {
                    is LibtopResult.Ok -> if (d.value.isNotEmpty()) library = library.copy(statusLabels = d.value)
                    is LibtopResult.Err -> Unit
                }
            }
            if (library.campusLabels.isEmpty()) {
                when (val d = withContext(Dispatchers.IO) { client.dict("campus") }) {
                    is LibtopResult.Ok -> if (d.value.isNotEmpty()) library = library.copy(campusLabels = d.value)
                    is LibtopResult.Err -> Unit
                }
            }
            when (val r = withContext(Dispatchers.IO) { client.reserves(page = nextPage, size = RESERVE_PAGE_SIZE) }) {
                is LibtopResult.Err -> {
                    if (r.unauthorized) expireSession()
                    else library = library.copy(reservesLoading = false, reservesError = r.message)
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

    fun loadMoreReserves() {
        if (library.reservesLoading || library.reservesFinished) return
        loadReservesInternal(reset = false)
    }

    /** 取消预约；成功后刷新列表。 */
    fun cancelReserve(reserveId: String) {
        if (library.cancellingId.isNotBlank()) return
        val target = library.reserves.firstOrNull { it.id == reserveId } ?: return
        library = library.copy(cancellingId = reserveId, reservesError = "")
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(cancellingId = "", loggedIn = false)
                return@launch
            }
            when (val r = withContext(Dispatchers.IO) { client.cancelReserve(target) }) {
                is LibtopResult.Err -> {
                    if (r.unauthorized) expireSession()
                    else library = library.copy(cancellingId = "", reservesError = r.message)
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
        busyJob = scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(busyLoading = false, loggedIn = false)
                return@launch
            }
            val spaceName = library.spaces.firstOrNull { it.id == room.icId }?.name ?: room.icName
            when (val r = withContext(Dispatchers.IO) { client.busySlots(spaceName, room.name, date) }) {
                is LibtopResult.Err -> {
                    if (library.busyRoomId != room.id || library.busyDate != key) return@launch
                    if (r.unauthorized) expireSession()
                    else library = library.copy(busyLoading = false, busyError = r.message)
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
        scope.launch {
            val client = LibtopClient.open(app)
            if (client == null) {
                library = library.copy(submitting = false, loggedIn = false)
                onDone("登录已失效，请重新登录")
                return@launch
            }
            when (val r = withContext(Dispatchers.IO) { client.createReserve(room.id, library.user.id, date, startMinutes, endMinutes) }) {
                is LibtopResult.Err -> {
                    library = library.copy(submitting = false)
                    if (r.unauthorized) expireSession()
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
