package com.like666.openlistmobile.data

import com.like666.openlistmobile.util.Paths
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.UUID

class ApiException(val code: Int, message: String) : Exception(message)

data class FileItem(
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val modified: String,
    val parent: String = "",
    val sign: String = ""
) {
    /** Absolute remote path. Search results carry their own parent. */
    fun absPath(fallbackDir: String): String =
        if (parent.isNotEmpty()) Paths.join(parent, name) else Paths.join(fallbackDir, name)
}

data class ListResult(
    val content: List<FileItem>,
    val total: Int,
    val write: Boolean,
    val provider: String = ""
)

data class GetResult(
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val sign: String,
    val rawUrl: String,
    val modified: String,
    val provider: String = ""
)

data class SearchResult(val items: List<FileItem>, val total: Int)

/**
 * Client for the OpenList (AList v3 compatible) HTTP API.
 * Auth: raw token in the `Authorization` header (no "Bearer " prefix).
 */
class OpenListApi(val server: ServerConfig, readTimeoutSec: Long = 60) {

    private val client: OkHttpClient = ApiClient.httpFor(server, readTimeoutSec)

    private fun base(): String = server.url.trimEnd('/')

    suspend fun list(
        path: String,
        page: Int = 1,
        perPage: Int = 200,
        orderBy: String = "name",
        order: String = "asc",
        refresh: Boolean = false
    ): ListResult {
        val data = postJson(
            "/api/fs/list",
            JSONObject()
                .put("path", path)
                .put("password", "")
                .put("page", page)
                .put("per_page", perPage)
                .put("refresh", refresh)
                .put("order", order)
                .put("order_by", orderBy)
        )
        val items = parseItems(data.optJSONArray("content"), path)
        return ListResult(
            content = items,
            total = data.optInt("total", items.size),
            write = data.optBoolean("write", true),
            provider = data.optString("provider", "")
        )
    }

    suspend fun get(path: String): GetResult {
        val data = postJson("/api/fs/get", JSONObject().put("path", path).put("password", ""))
        return GetResult(
            name = data.optString("name", Paths.name(path)),
            size = data.optLong("size", 0L),
            isDir = data.optBoolean("is_dir", false),
            sign = data.optString("sign", ""),
            rawUrl = data.optString("raw_url", ""),
            modified = data.optString("modified", ""),
            provider = data.optString("provider", "")
        )
    }

    suspend fun search(parent: String, keywords: String, page: Int = 1, perPage: Int = 50): SearchResult {
        val data = postJson(
            "/api/fs/search",
            JSONObject()
                .put("parent", parent)
                .put("keywords", keywords)
                .put("scope", 0)
                .put("page", page)
                .put("per_page", perPage)
                .put("password", "")
        )
        val items = parseItems(data.optJSONArray("content"), parent)
        return SearchResult(items, data.optInt("total", items.size))
    }

    suspend fun mkdir(path: String) {
        postJson("/api/fs/mkdir", JSONObject().put("path", path))
    }

    suspend fun rename(path: String, newName: String) {
        postJson("/api/fs/rename", JSONObject().put("path", path).put("name", newName))
    }

    suspend fun remove(dir: String, names: List<String>) {
        postJson("/api/fs/remove", JSONObject().put("dir", dir).put("names", JSONArray(names)))
    }

    suspend fun move(srcDir: String, dstDir: String, names: List<String>) {
        postJson(
            "/api/fs/move",
            JSONObject().put("src_dir", srcDir).put("dst_dir", dstDir).put("names", JSONArray(names))
        )
    }

    suspend fun copy(srcDir: String, dstDir: String, names: List<String>) {
        postJson(
            "/api/fs/copy",
            JSONObject().put("src_dir", srcDir).put("dst_dir", dstDir).put("names", JSONArray(names))
        )
    }

    /** Uploads a stream to `remotePath` via PUT /api/fs/put. Runs on the calling (IO) thread. */
    fun upload(remotePath: String, stream: InputStream, length: Long?, onProgress: (Long) -> Unit = {}) {
        val encoded = URLEncoder.encode(Paths.normalize(remotePath), "UTF-8").replace("+", "%20")
        val body = InputStreamRequestBody(stream, length, onProgress)
        val req = Request.Builder()
            .url(base() + "/api/fs/put")
            .header("Authorization", server.token)
            .header("File-Path", encoded)
            .put(body)
            .build()
        client.newCall(req).execute().use { resp ->
            handleResponse(resp)
        }
    }

    /** Returns a byte-streaming OkHttp response for a signed URL. The caller must close it. */
    fun openStream(url: String, withAuth: Boolean = true): Response {
        val b = Request.Builder().url(url)
        if (withAuth && server.token.isNotEmpty()) b.header("Authorization", server.token)
        val resp = client.newCall(b.build()).execute()
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            throw ApiException(code, "下载失败：HTTP $code")
        }
        return resp
    }

    /** Resolves a directly downloadable URL for a file using sign / raw_url. */
    fun downloadUrlFor(path: String, get: GetResult): String {
        if (get.rawUrl.startsWith("http://") || get.rawUrl.startsWith("https://")) return get.rawUrl
        if (get.sign.isNotEmpty()) {
            val sign = URLEncoder.encode(get.sign, "UTF-8")
            return "${base()}/d${Paths.encodePath(path)}?sign=$sign"
        }
        return "${base()}/d${Paths.encodePath(path)}"
    }

    suspend fun resolveDownloadUrl(path: String): String = downloadUrlFor(path, get(path))

    private fun parseItems(arr: JSONArray?, fallbackParent: String): List<FileItem> {
        val out = ArrayList<FileItem>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    FileItem(
                        name = o.optString("name"),
                        size = o.optLong("size", 0L),
                        isDir = o.optBoolean("is_dir", false),
                        modified = o.optString("modified", ""),
                        parent = o.optString("parent", ""),
                        sign = o.optString("sign", "")
                    )
                )
            }
        }
        return out
    }

    private fun postJson(path: String, body: JSONObject): JSONObject {
        val req = Request.Builder()
            .url(base() + path)
            .header("Authorization", server.token)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(req).execute().use { resp ->
            return handleResponse(resp)
        }
    }

    private fun handleResponse(resp: Response): JSONObject {
        val text = resp.body?.string().orEmpty()
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            if (!resp.isSuccessful) throw ApiException(resp.code, "HTTP ${resp.code}")
            throw ApiException(-1, "服务器返回了无法解析的内容")
        }
        val code = root.optInt("code", if (resp.isSuccessful) 200 else resp.code)
        if (!resp.isSuccessful || code != 200) {
            val msg = root.optString("message", "").ifBlank { "HTTP ${resp.code}" }
            throw ApiException(code, friendlyError(code, msg))
        }
        return root.optJSONObject("data") ?: JSONObject()
    }

    private fun friendlyError(code: Int, msg: String): String = when {
        code == 401 || code == 403 -> "登录已失效或没有权限（$msg），请到服务器列表重新登录"
        msg.contains("search not available", true) -> "服务端未开启搜索索引，暂不支持搜索"
        else -> msg
    }

    private class InputStreamRequestBody(
        private val stream: InputStream,
        private val length: Long?,
        private val onProgress: (Long) -> Unit
    ) : RequestBody() {
        override fun contentType(): okhttp3.MediaType = "application/octet-stream".toMediaType()
        override fun contentLength(): Long = length ?: -1L
        override fun writeTo(sink: BufferedSink) {
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = try {
                    stream.read(buf)
                } catch (e: IOException) {
                    throw e
                }
                if (n == -1) break
                sink.write(buf, 0, n)
                total += n
                onProgress(total)
            }
            sink.flush()
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        /** Logs in and returns a fresh token. Uses an ephemeral server id so the client is cached separately. */
        fun login(url: String, username: String, password: String, insecureTls: Boolean): String {
            val tmp = ServerConfig(
                id = "login-" + UUID.randomUUID(),
                name = "login",
                url = Paths.normalizeServerUrl(url),
                username = username,
                password = password,
                token = "",
                insecureTls = insecureTls
            )
            val body = JSONObject().put("username", username).put("password", password)
            val req = Request.Builder()
                .url(tmp.url + "/api/auth/login")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .build()
            ApiClient.httpFor(tmp, 30).newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val root = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    throw ApiException(resp.code, "服务器返回异常（HTTP ${resp.code}），请检查地址是否正确")
                }
                val code = root.optInt("code", resp.code)
                if (code != 200) {
                    val msg = root.optString("message", "登录失败")
                    throw ApiException(code, if (code == 401) "用户名或密码错误" else msg)
                }
                val token = root.optJSONObject("data")?.optString("token", "").orEmpty()
                if (token.isEmpty()) throw ApiException(-1, "登录成功但未返回 token")
                return token
            }
        }
    }
}