package com.like666.openlistmobile

import com.like666.openlistmobile.data.ApiException
import com.like666.openlistmobile.data.GetResult
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.data.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OpenListApiTest {

    private lateinit var server: MockWebServer
    private lateinit var cfg: ServerConfig

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cfg = ServerConfig(
            id = "test",
            name = "test",
            url = server.url("/").toString().trimEnd('/'),
            username = "admin",
            password = "pw",
            token = "tok123"
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun login_returnsToken() {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"token":"abc.def"}}"""
            )
        )
        val token = OpenListApi.login(cfg.url, "admin", "pw", false)
        assertEquals("abc.def", token)
        val req = server.takeRequest()
        assertEquals("/api/auth/login", req.path)
        assertEquals("POST", req.method)
        val body = JSONObject(req.body.readUtf8())
        assertEquals("admin", body.getString("username"))
        assertEquals("pw", body.getString("password"))
    }

    @Test
    fun login_wrongPasswordGivesFriendlyMessage() {
        server.enqueue(MockResponse().setBody("""{"code":401,"message":"Invalid username or password","data":null}"""))
        try {
            OpenListApi.login(cfg.url, "admin", "bad", false)
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(401, e.code)
            assertTrue(e.message!!.contains("用户名或密码错误"))
        }
    }

    @Test
    fun list_parsesItemsAndSendsAuthHeader() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":200,"message":"success","data":{"content":[
                    {"name":"docs","size":0,"is_dir":true,"modified":"2026-12-25T11:06:21.68+08:00","sign":""},
                    {"name":"a.txt","size":123,"is_dir":false,"modified":"2026-12-25T11:06:21.68+08:00","sign":"s"}
                ],"total":2,"write":true,"provider":"Local"}}"""
            )
        )
        val res = OpenListApi(cfg).list("/")
        assertEquals(2, res.total)
        assertTrue(res.content[0].isDir)
        assertEquals("a.txt", res.content[1].name)
        assertEquals(123L, res.content[1].size)
        val req = server.takeRequest()
        assertEquals("tok123", req.getHeader("Authorization"))
        assertEquals("/api/fs/list", req.path)
        val body = JSONObject(req.body.readUtf8())
        assertEquals("/", body.getString("path"))
        assertEquals(200, body.getInt("per_page"))
    }

    @Test
    fun searchNotAvailable_mapsToFriendlyMessage() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":404,"message":"search not available","data":null}"""))
        try {
            OpenListApi(cfg).search("/", "hello")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("未开启搜索索引"))
        }
    }

    @Test
    fun downloadUrl_prefersRawUrlThenSign() {
        val api = OpenListApi(cfg)
        val raw = api.downloadUrlFor("/a b/c.txt", GetResult("c.txt", 1, false, "sig", "http://x/p/a", "", ""))
        assertEquals("http://x/p/a", raw)
        val signed = api.downloadUrlFor("/a b/c.txt", GetResult("c.txt", 1, false, "abc=:0", "", "", ""))
        assertEquals("${cfg.url}/d/a%20b/c.txt?sign=abc%3D%3A0", signed)
        val plain = api.downloadUrlFor("/c.txt", GetResult("c.txt", 1, false, "", "", "", ""))
        assertEquals("${cfg.url}/d/c.txt", plain)
    }

    @Test
    fun upload_sendsEncodedFilePathHeader() {
        server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":null}"""))
        val payload = "hello upload".toByteArray()
        OpenListApi(cfg).upload("/本地/a b.txt", payload.inputStream(), payload.size.toLong())
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/fs/put", req.path)
        assertEquals("tok123", req.getHeader("Authorization"))
        assertEquals("%2F%E6%9C%AC%E5%9C%B0%2Fa%20b.txt", req.getHeader("File-Path"))
        assertEquals("hello upload", req.body.readUtf8())
    }

    @Test
    fun mkdirRenameRemoveMoveCopy_hitExpectedPaths() = runBlocking {
        repeat(5) { server.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":null}""")) }
        val api = OpenListApi(cfg)
        api.mkdir("/new")
        api.rename("/a.txt", "b.txt")
        api.remove("/", listOf("a.txt"))
        api.move("/src", "/dst", listOf("x"))
        api.copy("/src", "/dst", listOf("x"))
        val paths = List(5) { server.takeRequest().path }
        assertEquals(listOf("/api/fs/mkdir", "/api/fs/rename", "/api/fs/remove", "/api/fs/move", "/api/fs/copy"), paths)
    }
}