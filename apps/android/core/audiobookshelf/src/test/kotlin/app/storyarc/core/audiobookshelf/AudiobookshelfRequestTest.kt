package app.storyarc.core.audiobookshelf

import app.storyarc.core.model.AudiobookshelfAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** The requests are data: the token travels in a header and never in a URL. */
class AudiobookshelfRequestTest {
    private val account = AudiobookshelfAccount("https://abs.example.test/", "ann", "SECRET-TOKEN-VALUE")

    @Test
    fun `every call after login carries the bearer token in a header`() {
        val requests = listOf(
            AbsRequest.libraries(account), AbsRequest.items(account, "lib_1", 2, 20), AbsRequest.item(account, "li_1"),
            AbsRequest.cover(account, "li_1"), AbsRequest.file(account, "li_1", "11"),
            AbsRequest.progress(account, "li_1"), AbsRequest.push(account, "li_1", 1.0, 2.0, false),
        )
        for (request in requests) {
            assertEquals("Bearer SECRET-TOKEN-VALUE", request.headers["Authorization"])
            assertFalse(request.url, request.url.contains("SECRET-TOKEN-VALUE"))
        }
    }

    @Test
    fun `urls are built from the documented routes`() {
        assertEquals("https://abs.example.test/api/libraries/lib_1/items?limit=20&page=2&sort=media.metadata.title", AbsRequest.items(account, "lib_1", 2, 20).url)
        assertEquals("https://abs.example.test/api/items/li_1/file/11/download", AbsRequest.file(account, "li_1", "11").url)
        assertEquals("https://abs.example.test/api/items/a%2Fb?expanded=1", AbsRequest.item(account, "a/b").url)
    }

    @Test
    fun `an id that names a directory is refused`() {
        for (id in listOf("", ".", "..")) {
            assertThrows(AbsError.BadId::class.java) { AbsRequest.item(account, id) }
            assertThrows(AbsError.BadId::class.java) { AbsRequest.file(account, "li_1", id) }
        }
    }

    @Test
    fun `no printed form holds the token or the password`() {
        val printed = listOf(
            account.toString(), AbsRequest.item(account, "li_1").toString(),
            AbsRequest.login("https://abs.example.test/", "ann", "hunter2").toString(),
        )
        for (text in printed) {
            assertFalse(text, "SECRET-TOKEN-VALUE" in text || "hunter2" in text)
        }
    }

    @Test
    fun `login posts the user and password as JSON and sends no token`() {
        val request = AbsRequest.login("https://abs.example.test/", "ann", "p\"w")

        assertEquals("POST https://abs.example.test/login", "${request.method} ${request.url}")
        assertEquals("""{"username":"ann","password":"p\"w"}""", request.body)
        assertFalse(request.headers.containsKey("Authorization"))
    }
}
