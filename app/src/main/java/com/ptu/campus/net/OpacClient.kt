package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 图书馆馆藏检索（mfindptu.libsp.cn 超星发现）。匿名即可检索，不需要登录。
 * 只做搜索与「在架/馆藏/电子书数量」补充，不实现借阅、续借等需登录的闭环。
 */
class OpacClient(
    private val baseUrl: String = BASE,
    private val http: OkHttpClient = OpacClient.defaultHttp(),
) {
    /** 检索结果条目。数量字段缺失时为 0，界面按 0 不展示或显示为空。 */
    data class Book(
        val recordId: Long,
        val title: String,
        val author: String = "",
        val publisher: String = "",
        val publishYear: String = "",
        val isbn: String = "",
        val callNo: String = "",
        val docName: String = "",
        val abstractText: String = "",
        /** 实体馆藏数量（同一条记录下多个副本合计）。 */
        val physicalCount: Int = 0,
        /** 当前在架数量（补充接口返回）。 */
        val onShelfCount: Int = 0,
        /** 电子资源数量（补充接口返回）。 */
        val eCount: Int = 0,
    ) {
        val hasPhysical: Boolean get() = physicalCount > 0
        val hasOnShelf: Boolean get() = onShelfCount > 0
        val hasEbook: Boolean get() = eCount > 0
    }

    data class Page(val items: List<Book>, val total: Int)

    fun search(keyword: String, page: Int, rows: Int = 10): LibtopResult<Page> {
        if (keyword.isBlank()) return LibtopResult.Err("请输入检索词")
        val body = searchBody(keyword.trim(), page.coerceAtLeast(1), rows)
        return call("POST", "/find/unify/search", body = body) { text ->
            val root = runCatching { JSONObject(text) }.getOrNull()
                ?: return@call LibtopResult.Err("检索结果解析失败")
            val success = root.optBoolean("success", false)
            if (!success) {
                return@call LibtopResult.Err(root.optString("message", "检索失败").ifBlank { "检索失败" })
            }
            val data = root.optJSONObject("data") ?: return@call LibtopResult.Err(root.optString("message", "检索失败").ifBlank { "检索失败" })
            val numFound = data.optInt("numFound", 0)
            val arr = data.optJSONArray("searchResult") ?: JSONArray()
            val books = (0 until arr.length()).mapNotNull { i -> parseItem(arr.optJSONObject(i)) }
            LibtopResult.Ok(Page(books, numFound))
        }
    }

    /**
     * 批量补充在架 / 馆藏 / 电子书数量：每批最多 10 条，失败不影响主结果。
     */
    fun enrich(books: List<Book>): List<Book> {
        if (books.isEmpty()) return books
        val enriched = ArrayList<Book>(books.size)
        val batchSize = 10
        var start = 0
        while (start < books.size) {
            val batch = books.subList(start, minOf(start + batchSize, books.size))
            val body = JSONObject().also { root ->
                val items = JSONArray()
                batch.forEach { b ->
                    items.put(JSONObject().also { it.put("title", b.title).put("isbn", b.isbn).put("recordId", b.recordId) })
                }
                root.put("items", items)
            }
            val call = call("POST", "/find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl", body = body) { text ->
                val root = runCatching { JSONObject(text) }.getOrNull() ?: return@call LibtopResult.Err("补充信息解析失败")
                val data = root.optJSONObject("data")
                if (data == null) {
                    LibtopResult.Ok<List<Book>>(emptyList())
                } else {
                    LibtopResult.Ok(
                        batch.map { b ->
                            val one = data.optJSONObject(b.recordId.toString()) ?: return@map b
                            b.copy(
                                onShelfCount = one.optInt("onShelfCount", b.onShelfCount),
                                eCount = one.optInt("eCount", b.eCount),
                            )
                        }
                    )
                }
            }
            val got = when (val r = call) {
                is LibtopResult.Ok -> r.value
                is LibtopResult.Err -> emptyList()
            }
            enriched.addAll(got)
            start += batchSize
        }
        return enriched
    }

    private fun parseItem(o: JSONObject?): Book? {
        if (o == null) return null
        val id = o.optLong("recordId", 0L)
        val title = clean(o.optString("title", ""))
        if (id == 0L && title.isEmpty()) return null
        return Book(
            recordId = id,
            title = title,
            author = clean(o.optString("author", "")),
            publisher = clean(o.optString("publisher", "")),
            publishYear = clean(o.optString("publishYear", "")),
            isbn = clean(o.optString("isbn", "")),
            callNo = clean(o.optString("callNo", "")),
            docName = clean(o.optString("docName", "")),
            abstractText = clean(o.optString("adstract", "")).ifBlank { clean(o.optString("ddAbstract", "")) },
            physicalCount = o.optInt("physicalCount", 0).coerceAtLeast(0),
        )
    }

    private fun searchBody(keyword: String, page: Int, rows: Int): JSONObject =
        JSONObject().also { root ->
            root.put("docCode", JSONArray().put(JSONObject.NULL))
            root.put("litCode", JSONArray())
            root.put("searchFieldContent", keyword)
            root.put("searchField", "keyWord")
            root.put("matchMode", "2")
            root.put("resourceType", JSONArray())
            root.put("subject", JSONArray())
            root.put("discode1", JSONArray())
            root.put("publisher", JSONArray())
            root.put("locationId", JSONArray())
            root.put("collectionName", JSONArray())
            root.put("author", JSONArray())
            root.put("langCode", JSONArray())
            root.put("countryCode", JSONArray())
            root.put("publishBegin", JSONObject.NULL)
            root.put("publishEnd", JSONObject.NULL)
            root.put("coreInclude", JSONArray())
            root.put("ddType", JSONArray())
            root.put("verifyStatus", JSONArray())
            root.put("group", JSONArray())
            root.put("sortField", "relevance")
            root.put("sortClause", "desc")
            root.put("page", page)
            root.put("rows", rows)
            root.put("onlyOnShelf", JSONObject.NULL)
            root.put("campusId", JSONArray())
            root.put("curLocationId", JSONArray())
            root.put("eCollectionIds", JSONArray())
            root.put("kindNo", JSONArray())
            root.put("libCode", JSONArray())
            root.put("neweCollectionIds", JSONArray())
            root.put("searchItems", JSONObject.NULL)
            root.put("newCoreInclude", JSONArray())
            root.put("customSub", JSONArray())
            root.put("customSub0", JSONArray())
            root.put("indexSearch", 1)
        }

    private fun clean(text: String): String {
        val s = text.trim()
        return if (s.equals("null", ignoreCase = true)) "" else LibHtml.strip(s)
    }

    private fun <T> call(
        method: String,
        path: String,
        body: JSONObject,
        handle: (String) -> LibtopResult<T>,
    ): LibtopResult<T> = try {
        val req = Request.Builder()
            .url(buildUrl(path))
            .header("User-Agent", OpacClient.UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", OpacClient.BASE)
            .header("Referer", OpacClient.BASE + "/")
            .header("groupCode", OpacClient.GROUP_CODE)
            .header("mappingPath", "")
            .method(method, body.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code !in 200..299) {
                return@call LibtopResult.Err("检索接口 HTTP ${resp.code}")
            }
            handle(text)
        }
    } catch (e: Exception) {
        LibtopResult.Err("检索请求失败：${e.message ?: e.javaClass.simpleName}")
    }

    private fun buildUrl(path: String): String {
        val base = if (baseUrl.endsWith("/")) baseUrl.removeSuffix("/") else baseUrl
        return base + path
    }

    companion object {
        const val BASE = "https://mfindptu.libsp.cn"
        const val UA = "PTU-Campus/1.0"
        const val GROUP_CODE = "201421"
        private val JSON_MEDIA = "application/json;charset=UTF-8".toMediaType()

        private fun defaultHttp(): OkHttpClient =
            HttpClients.builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .build()

        fun forTest(baseUrl: String): OpacClient = OpacClient(baseUrl = baseUrl, http = defaultHttp())
    }
}