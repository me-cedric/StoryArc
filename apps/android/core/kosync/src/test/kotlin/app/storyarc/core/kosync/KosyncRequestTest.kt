package app.storyarc.core.kosync

import app.storyarc.core.model.KosyncAccount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The requests a kosync server is sent and how its answers are read.
 *
 * Mirrors iOS's `KosyncRequestTests`, case for case.
 */
class KosyncRequestTest {

    private val account = KosyncAccount(
        address = "https://sync.example.com/base",
        user = "ann",
        key = "5ebe2294ecd0e0f08eab7690d2a6ee69",
        deviceId = "dev1",
    )

    @Test
    fun `the key is the MD5 of the password, in lowercase hex`() {
        assertEquals("5ebe2294ecd0e0f08eab7690d2a6ee69", KosyncAccount.key("secret"))
    }

    @Test
    fun `every request carries the KOReader headers`() {
        val request = KosyncRequest.authorize(account)
        assertEquals("https://sync.example.com/base/users/auth", request.url)
        assertEquals("GET", request.method)
        assertEquals("application/vnd.koreader.v1+json", request.headers["Accept"])
        assertEquals("ann", request.headers["x-auth-user"])
        assertEquals(account.key, request.headers["x-auth-key"])
    }

    @Test
    fun `a pull names the document in the path`() {
        val request = KosyncRequest.progress("abc", account)
        assertEquals("https://sync.example.com/base/syncs/progress/abc", request.url)
        assertEquals("GET", request.method)
    }

    @Test
    fun `a push is a PUT with the five fields KOReader requires`() {
        val request = KosyncRequest.push("abc", "5", 0.4, account, "StoryArc")
        assertEquals("PUT", request.method)
        assertEquals("application/json", request.headers["Content-Type"])
        val json = Json.parseToJsonElement(request.body!!).jsonObject
        assertEquals("abc", json.getValue("document").jsonPrimitive.content)
        assertEquals("5", json.getValue("progress").jsonPrimitive.content)
        assertEquals(0.4, json.getValue("percentage").jsonPrimitive.double, 0.0)
        assertEquals("StoryArc", json.getValue("device").jsonPrimitive.content)
        assertEquals("dev1", json.getValue("device_id").jsonPrimitive.content)
    }

    @Test
    fun `an answer with a percentage is a record`() {
        val body = """{"document":"abc","progress":"7","percentage":0.5,"device":"Kindle","device_id":"k"}"""
        assertEquals(KosyncRemote("abc", "7", 0.5, "Kindle", "k"), KosyncRemote.parse(body))
    }

    @Test
    fun `an empty answer is no record`() {
        assertNull(KosyncRemote.parse("{}"))
        assertNull(KosyncRemote.parse("nonsense"))
    }
}
