package app.storyarc.core.komga

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.RawHttp
import app.storyarc.core.catalogue.RawHttpError
import app.storyarc.core.catalogue.UntrustedCertificate
import java.io.IOException
import kotlinx.serialization.json.Json

/**
 * A Komga server, and what StoryArc asks it.
 *
 * **Built against Komga's published OpenAPI document and the mock in `scripts/komga-server.mjs`,
 * not against a live server.** iOS's `KomgaClient` makes the same requests.
 *
 * An API key creates no session on Komga, so there is no token to mint or renew: the credential
 * header goes on every request, and a 401 or 403 means the secret is wrong. The transport is
 * [RawHttp], which sends `PATCH` (the progress route needs it), applies the certificate pins
 * before it writes a byte, does not follow a redirect, and bounds every answer.
 */
class KomgaClient(
    val address: KomgaAddress,
    pins: CertificatePins = defaultPins,
    private val http: RawHttp = RawHttp(pins),
) {
    companion object {
        /** The app's one pin set, handed in by `AppDependencies`. Empty until then. */
        @Volatile
        var defaultPins: CertificatePins = CertificatePins()

        /** How many entries one list request asks for. */
        const val PAGE_SIZE = 50

        private val json = Json { ignoreUnknownKeys = true }
    }

    /** Asks who the secret belongs to, and nothing else. */
    suspend fun connect(): KomgaIdentity =
        KomgaIdentity(decode<KomgaUser>(get("v2/users/me")).email)

    suspend fun libraries(): List<KomgaLibrary> = decode(get("v1/libraries"))

    suspend fun series(libraryId: String? = null, page: Int = 0): KomgaPage<KomgaSeries> = decode(
        get(
            "v1/series",
            listOfNotNull(libraryId?.let { "library_id" to it }) + paging(page, "metadata.titleSort"),
        ),
    )

    suspend fun seriesDetail(id: String): KomgaSeries = decode(get("v1/series/${KomgaAddress.segment(id)}"))

    suspend fun book(id: String): KomgaBook = decode(get("v1/books/${KomgaAddress.segment(id)}"))

    suspend fun books(seriesId: String, page: Int = 0): KomgaPage<KomgaBook> = decode(
        get("v1/series/${KomgaAddress.segment(seriesId)}/books", paging(page, "metadata.numberSort")),
    )

    suspend fun readLists(page: Int = 0): KomgaPage<KomgaReadList> = decode(get("v1/readlists", paging(page)))

    suspend fun readListBooks(id: String, page: Int = 0): KomgaPage<KomgaBook> =
        decode(get("v1/readlists/${KomgaAddress.segment(id)}/books", paging(page)))

    suspend fun collections(page: Int = 0): KomgaPage<KomgaCollection> = decode(get("v1/collections", paging(page)))

    suspend fun collectionSeries(id: String, page: Int = 0): KomgaPage<KomgaSeries> =
        decode(get("v1/collections/${KomgaAddress.segment(id)}/series", paging(page)))

    /** Covers, as image bytes. The credential travels in the header, never in the address. */
    suspend fun seriesCover(id: String): ByteArray = get("v1/series/${KomgaAddress.segment(id)}/thumbnail")

    suspend fun bookCover(id: String): ByteArray = get("v1/books/${KomgaAddress.segment(id)}/thumbnail")

    suspend fun readListCover(id: String): ByteArray = get("v1/readlists/${KomgaAddress.segment(id)}/thumbnail")

    suspend fun collectionCover(id: String): ByteArray = get("v1/collections/${KomgaAddress.segment(id)}/thumbnail")

    /**
     * Writes the reader's place. [page] counts from 1, as Komga does. A book at its last page is
     * sent with [completed], which is what marks it read.
     */
    suspend fun setProgress(bookId: String, page: Int, completed: Boolean) {
        val body = json.encodeToString(KomgaProgressBody.serializer(), KomgaProgressBody(page, completed))
        send("PATCH", "v1/books/${KomgaAddress.segment(bookId)}/read-progress", emptyList(), body)
    }

    /** Marks a book read, without moving the page. */
    suspend fun markRead(bookId: String) {
        val body = json.encodeToString(KomgaProgressBody.serializer(), KomgaProgressBody(completed = true))
        send("PATCH", "v1/books/${KomgaAddress.segment(bookId)}/read-progress", emptyList(), body)
    }

    /** Marks a book unread and drops its page. */
    suspend fun markUnread(bookId: String) {
        send("DELETE", "v1/books/${KomgaAddress.segment(bookId)}/read-progress", emptyList(), null)
    }

    /**
     * The header the download queue puts on a book request. The file is not read here: a book
     * can be hundreds of megabytes and goes to disk through the app's one queue.
     */
    fun authorization(): Pair<String, String> = address.credentialHeader

    private fun paging(page: Int, sort: String? = null): List<Pair<String, String>> =
        listOfNotNull("page" to page.toString(), "size" to PAGE_SIZE.toString(), sort?.let { "sort" to it })

    private suspend fun get(path: String, query: List<Pair<String, String>> = emptyList()): ByteArray =
        send("GET", path, query, null)

    private suspend fun send(method: String, path: String, query: List<Pair<String, String>>, body: String?): ByteArray {
        if (address.refusesClearTextCredentials) throw KomgaError.ClearTextCredentials
        val (name, value) = address.credentialHeader
        val headers = buildMap {
            put(name, value)
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json")
        }
        val answer = try {
            http.send(method, address.endpoint(path, query), headers, body?.toByteArray())
        } catch (error: RawHttpError) {
            throw when (error) {
                is RawHttpError.Untrusted -> KomgaError.Untrusted(error.certificate)
                RawHttpError.BadUrl -> KomgaError.BadAddress
                RawHttpError.Hostile -> KomgaError.UnexpectedResponse
                RawHttpError.Unreachable -> KomgaError.Unreachable
            }
        }
        return when (answer.status) {
            in 200..299 -> answer.body
            401, 403 -> throw KomgaError.Unauthorized
            404 -> throw KomgaError.RouteMissing(path)
            else -> throw KomgaError.Http(answer.status)
        }
    }

    private inline fun <reified T> decode(body: ByteArray): T =
        runCatching { json.decodeFromString<T>(String(body)) }.getOrElse { throw KomgaError.UnexpectedResponse }
}

/** Who the reader is on this server. */
data class KomgaIdentity(val username: String)

/** Why a Komga server did not answer the way it should. */
sealed class KomgaError(message: String) : IOException(message) {
    data object BadAddress : KomgaError("bad address")

    data object UnexpectedResponse : KomgaError("unexpected response")

    /** Nothing answered. A normal state: the source is grey. */
    data object Unreachable : KomgaError("host unreachable")

    /** 401 or 403. The one state that asks the reader to enter a new secret. */
    data object Unauthorized : KomgaError("credential rejected")

    /** The credential was about to travel in clear text to a host off the local network. */
    data object ClearTextCredentials : KomgaError("credential refused over http")

    /** 404. This server has no such route or no such thing. */
    data class RouteMissing(val path: String) : KomgaError("no route $path")

    data class Untrusted(val certificate: UntrustedCertificate) : KomgaError("untrusted certificate")

    /** A redirect, a server error, or any other status. */
    data class Http(val status: Int) : KomgaError("http $status")
}
