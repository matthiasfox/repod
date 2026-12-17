package org.repod.app.transfer

import android.content.Context
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.repod.app.library.Covers
import org.repod.app.library.LibraryBackup
import org.repod.app.library.LibraryStore
import org.repod.app.library.flattened
import org.repod.app.library.label
import org.repod.app.settings.VolumeControl
import org.repod.app.spotify.Spotify
import org.repod.app.spotify.SpotifyConnection
import org.repod.app.spotify.SpotifyItem
import org.repod.app.spotify.SpotifySettings
import org.repod.app.ui.components.builtInCoverBitmap

/**
 * "Options over Wi-Fi": the local web page for setting up rePod from a computer, started only from the
 * authenticated options ([RemoteSetup]) and ended after 15 idle minutes or with "End". It accepts connections
 * only from private/link-local addresses and requires the one-time code shown on the device; writes must come
 * from the page itself (same origin).
 *
 * What the page can do (user decisions 10 December): upload music and images; approve albums and sort them
 * into categories; manage categories and the cover library; set up Spotify (Client ID, approving the user's own
 * playlists and albums, their categories, disconnecting); set the maximum volume; download and restore a
 * backup. It shows Spotify names, and the browser loads Spotify artwork directly from Spotify's image hosts.
 * It never serves stored audio, the Spotify token, credentials or other device data, and cannot leave the
 * kiosk, remove it or install updates. The server itself makes no outgoing connections except the Spotify
 * Web API requests of the existing Spotify integration; [MdnsResponder] only announces "repod.local" locally.
 */
class TransferServer(private val context: Context) {
    data class State(
        val running: Boolean = false,
        val address: String? = null,
        val port: Int = 0,
        /** "repod.local" (or "repod-2.local" …) once the local name has been claimed. */
        val hostName: String? = null,
        val code: String = "",
        val received: Int = 0,
        val lastTitle: String? = null,
        val failed: Int = 0,
    ) {
        /** Always works: the numeric address, also used for the QR code. */
        val url get() = address?.let { "http://$it" + if (port == 80) "" else ":$port" }
        val nameUrl get() = hostName?.let { "http://$it" + if (port == 80) "" else ":$port" }
    }

    private val library = LibraryStore(context)
    private val random = SecureRandom()
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private val sessions = Collections.synchronizedSet(mutableSetOf<String>())
    private val active = AtomicBoolean(false)
    @Volatile private var server: ServerSocket? = null
    @Volatile private var wrongCodes = 0
    /** Default for uploads without an explicit choice from the page. */
    @Volatile var approveUploads = true
    @Volatile var lastActivity = 0L
        private set
    /** "End" in the browser; [RemoteSetup] stops the whole session. */
    @Volatile var onEnd: () -> Unit = {}
    /** The user's Spotify playlists and albums, loaded once per session (names only in memory). */
    @Volatile private var spotifyLibrary: List<SpotifyItem>? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var workers = Executors.newFixedThreadPool(4)
    @Volatile private var mdns: MdnsResponder? = null

    fun start(): Boolean {
        if (active.get()) return true
        val ip = localAddress() ?: return false
        val socket = PORTS.firstNotNullOfOrNull { port -> runCatching { ServerSocket(port) }.getOrNull() } ?: return false
        if (workers.isShutdown) workers = Executors.newFixedThreadPool(4)
        server = socket
        active.set(true)
        sessions.clear()
        wrongCodes = 0
        lastActivity = android.os.SystemClock.elapsedRealtime()
        mutableState.value = State(running = true, address = ip, port = socket.localPort, code = newCode())
        Thread({ acceptLoop(socket) }, "rePod-transfer").apply { isDaemon = true }.start()
        // Claiming the name takes about two seconds of probing; the numeric address works meanwhile.
        Thread({
            val responder = MdnsResponder(context, InetAddress.getByName(ip) as Inet4Address)
            val name = responder.start()
            if (name != null && active.get() && server === socket) {
                mdns = responder
                mutableState.value = mutableState.value.copy(hostName = name)
            } else responder.stop()
        }, "rePod-mdns-start").apply { isDaemon = true }.start()
        return true
    }

    fun stop() {
        active.set(false)
        runCatching { server?.close() }
        server = null
        mdns?.stop()
        mdns = null
        sessions.clear()
        spotifyLibrary = null
        workers.shutdownNow()
        mutableState.value = State()
    }

    private fun newCode() = (random.nextInt(900_000) + 100_000).toString()

    private fun acceptLoop(socket: ServerSocket) {
        while (active.get() && !socket.isClosed) {
            val client = try { socket.accept() } catch (_: SocketException) { break } catch (_: Exception) { continue }
            if (!isLocal(client.inetAddress)) { runCatching { client.close() }; continue }
            try { workers.execute { client.use(::handle) } } catch (_: Exception) { runCatching { client.close() } }
        }
    }

    private class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: InputStream) {
        val contentLength get() = headers["content-length"]?.toLongOrNull() ?: -1
        fun cookie(name: String) = headers["cookie"]?.split(';')?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
    }

    private fun handle(client: Socket) {
        client.soTimeout = 30_000
        val input = BufferedInputStream(client.getInputStream())
        val output = client.getOutputStream()
        val request = try { readRequest(input) } catch (_: Exception) { respond(output, 400, "text/plain", "Bad request"); return } ?: return
        val key = "${request.method} ${request.path}"
        // The page's status poll shows the countdown; it must not keep the session alive by itself.
        if (key != "GET /api/status") lastActivity = android.os.SystemClock.elapsedRealtime()
        val authorized = request.cookie("repod")?.let { it in sessions } == true
        // Changes come only from this page itself: browsers send Origin with every cross-site write.
        val sameOrigin = request.headers["origin"].let { it == null || it == "http://" + request.headers["host"] }
        when {
            key == "GET /" -> respond(output, 200, "text/html; charset=utf-8", page())
            key == "GET /font.ttf" -> respond(output, 200, "font/ttf", font(), "Cache-Control: max-age=86400\r\n")
            key == "GET /spotify-logo.svg" -> respond(output, 200, "image/svg+xml", spotifyLogo, "Cache-Control: max-age=86400\r\n")
            key == "POST /api/login" -> login(request, output)
            !authorized -> respond(output, 401, "application/json", """{"error":"code"}""")
            request.method != "GET" && !sameOrigin -> respond(output, 403, "application/json", """{"error":"origin"}""")
            key == "GET /api/status" -> respond(output, 200, "application/json", JSONObject()
                .put("remaining", ((lastActivity + RemoteSetup.IDLE_MS - android.os.SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)).toString())
            key == "POST /api/end" -> { respond(output, 200, "application/json", """{"ok":true}"""); onEnd() }
            key == "GET /api/device" -> respond(output, 200, "application/json", deviceJson())
            key == "POST /api/device" -> device(readJson(request), output)
            key == "GET /api/spotify" -> respond(output, 200, "application/json; charset=utf-8", spotifyJson(request.query["reload"] == "1"))
            key == "POST /api/spotify/client" -> ok(output, readJson(request)?.optString("clientId")?.let { SpotifySettings(context).setClientId(it) } == true)
            key == "POST /api/spotify/item" -> spotifyItem(readJson(request), output)
            key == "POST /api/spotify/forget" -> { onMain { Spotify.forget(context) }; spotifyLibrary = null; ok(output, true) }
            key == "GET /api/library" -> respond(output, 200, "application/json; charset=utf-8", libraryJson())
            key == "GET /api/image" -> image(library.coverImage(request.query["name"].orEmpty()), output)
            key == "GET /api/original" -> image(request.query["id"]?.let(library::originalArtwork), output)
            key == "GET /api/builtin" -> builtIn(request.query["i"]?.toIntOrNull(), output)
            key == "GET /api/backup" -> respond(output, 200, "application/json; charset=utf-8", LibraryBackup.export(context),
                "Content-Disposition: attachment; filename=\"repod-backup-${java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())}.json\"\r\n")
            key == "PUT /api/upload" -> upload(request, output)
            key == "PUT /api/cover" -> cover(request, output)
            key == "PUT /api/image" -> cover(request, output)
            key == "DELETE /api/image" -> ok(output, library.deleteCoverImage(request.query["name"].orEmpty()))
            key == "POST /api/album" -> album(readJson(request), output)
            key == "POST /api/category" -> category(readJson(request), output)
            key == "PUT /api/restore" -> restore(request, output)
            else -> respond(output, 404, "text/plain", "Not found")
        }
    }

    private fun ok(output: OutputStream, success: Boolean) =
        respond(output, if (success) 200 else 422, "application/json", if (success) """{"ok":true}""" else """{"error":"rejected"}""")

    private fun readJson(request: Request): JSONObject? {
        val length = request.contentLength
        if (length !in 1..MAX_JSON) return null
        return runCatching { JSONObject(String(readExactly(request.body, length.toInt()))) }.getOrNull()
    }

    private fun image(file: java.io.File?, output: OutputStream) {
        if (file == null || !file.isFile) { respond(output, 404, "text/plain", "Not found"); return }
        respond(output, 200, "image/jpeg", file.readBytes(), "Cache-Control: private, max-age=600\r\n")
    }

    private val builtInCache = java.util.concurrent.ConcurrentHashMap<Int, ByteArray>()
    private fun builtIn(index: Int?, output: OutputStream) {
        if (index == null || index !in 0 until Covers.COUNT) { respond(output, 404, "text/plain", "Not found"); return }
        val png = builtInCache.getOrPut(index) {
            val bitmap = builtInCoverBitmap(index, 160)
            ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it); bitmap.recycle() }.toByteArray()
        }
        respond(output, 200, "image/png", png, "Cache-Control: private, max-age=86400\r\n")
    }

    /** Approval, categories (parents are added) and cover of one album. */
    private fun album(json: JSONObject?, output: OutputStream) {
        val id = json?.optString("id")
        if (id == null || library.localCollections().none { it.id == id }) { ok(output, false); return }
        if (json.has("approved")) library.setApproved(id, json.getBoolean("approved"))
        json.optJSONArray("categories")?.let { array -> library.setCategories(id, (0 until array.length()).mapTo(HashSet(), array::getString)) }
        val cover = json.optJSONObject("cover")?.let(LibraryBackup::cover)
        ok(output, cover == null || library.chooseCover(id, cover))
    }

    private fun category(json: JSONObject?, output: OutputStream) {
        val id = json?.optString("id").orEmpty()
        val parent = json?.optString("parent")?.takeIf(String::isNotEmpty)
        ok(output, when (json?.optString("action")) {
            "add" -> library.addCategory(json.optString("name"), parent)
            "rename" -> library.renameCategory(id, json.optString("name"))
            "move" -> library.moveCategory(id, parent)
            "sort" -> library.setCategorySort(id, org.repod.app.library.CategorySort.of(json.optString("sort")))
            "delete" -> library.categories().any { it.id == id }.also { known ->
                if (known) { library.removeCategory(id); SpotifySettings(context).removeCategory(id) }
            }
            "cover" -> json.optJSONObject("cover")?.let(LibraryBackup::cover)?.let { library.chooseCover(id, it) } ?: false
            else -> false
        })
    }

    private fun restore(request: Request, output: OutputStream) {
        val length = request.contentLength
        if (length !in 1..MAX_BACKUP) { respond(output, 413, "application/json", """{"error":"size"}"""); return }
        val result = try { LibraryBackup.restore(context, readExactly(request.body, length.toInt())) }
            catch (_: IllegalArgumentException) { respond(output, 422, "application/json", """{"error":"backup"}"""); return }
        respond(output, 200, "application/json; charset=utf-8", JSONObject().put("ok", true).put("categories", result.categories)
            .put("albums", result.albums).put("missing", JSONArray(result.missing)).put("spotify", result.spotify).put("images", result.images).put("settings", result.settings).toString())
    }

    private fun login(request: Request, output: OutputStream) {
        val length = request.contentLength
        if (length !in 1..200) { respond(output, 400, "application/json", """{"error":"code"}"""); return }
        val code = String(readExactly(request.body, length.toInt())).substringAfter("code=").filter(Char::isDigit)
        val expected = mutableState.value.code
        if (expected.isNotEmpty() && code == expected) {
            val token = ByteArray(24).also(random::nextBytes).joinToString("") { "%02x".format(it) }
            sessions += token
            wrongCodes = 0
            respond(output, 200, "application/json", """{"ok":true}""",
                "Set-Cookie: repod=$token; Path=/; HttpOnly; SameSite=Strict\r\n")
        } else {
            // Guessing is bounded: after five wrong codes the device shows a fresh one.
            if (++wrongCodes >= 5) { wrongCodes = 0; mutableState.value = mutableState.value.copy(code = newCode()) }
            Thread.sleep(800)
            respond(output, 403, "application/json", """{"error":"code"}""")
        }
    }

    private fun upload(request: Request, output: OutputStream) {
        val name = request.query["name"]?.let(LibraryStore::cleanName)
        val length = request.contentLength
        if (name == null || !LibraryStore.isAcceptedUpload(name)) { respond(output, 415, "application/json", """{"error":"type"}"""); return }
        if (length <= 0 || length > MAX_FILE) { respond(output, 413, "application/json", """{"error":"size"}"""); return }
        if (length > library.availableBytes()) { respond(output, 507, "application/json", """{"error":"space"}"""); return }
        val target = library.uploadTarget()
        try {
            target.outputStream().use { copyExactly(request.body, it, length) }
            val approve = request.query["approve"]?.let { it == "1" } ?: approveUploads
            val result = library.importUpload(target, request.query["folder"], name, approve)
            mutableState.value = mutableState.value.let { it.copy(received = it.received + if (result.duplicate) 0 else 1,
                lastTitle = result.trackTitle ?: result.collectionTitle) }
            respond(output, 200, "application/json; charset=utf-8", JSONObject().put("ok", true).put("album", result.collectionTitle)
                .put("duplicate", result.duplicate).toString())
        } catch (_: Exception) {
            target.delete()
            mutableState.value = mutableState.value.let { it.copy(failed = it.failed + 1) }
            runCatching { respond(output, 422, "application/json", """{"error":"audio"}""") }
        }
    }

    /** An image for the cover library; with an album or category id it also becomes that cover. */
    private fun cover(request: Request, output: OutputStream) {
        val id = request.query["id"]
        val name = request.query["name"].orEmpty().lowercase()
        val length = request.contentLength
        if (id != null && library.categories().none { it.id == id } && library.localCollections().none { it.id == id }) {
            respond(output, 404, "application/json", """{"error":"album"}"""); return
        }
        if (!(name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png"))) { respond(output, 415, "application/json", """{"error":"type"}"""); return }
        if (length <= 0 || length > MAX_COVER) { respond(output, 413, "application/json", """{"error":"size"}"""); return }
        val target = library.uploadTarget()
        try {
            target.outputStream().use { copyExactly(request.body, it, length) }
            val image = library.addCoverImage(target)
            if (id != null) library.chooseCover(id, LibraryStore.CoverChoice.Image(image))
            respond(output, 200, "application/json; charset=utf-8", JSONObject().put("ok", true).put("image", image).toString())
        } catch (_: Exception) {
            target.delete()
            runCatching { respond(output, 422, "application/json", """{"error":"image"}""") }
        }
    }

    /** Everything the page needs to organise the local library; no audio. */
    private fun libraryJson(): String {
        val categories = library.categories()
        return JSONObject()
            .put("albums", JSONArray().apply {
                library.localCollections().forEach { album -> put(JSONObject().put("id", album.id).put("title", album.title).put("subtitle", album.subtitle)
                    .put("tracks", album.tracks.size).put("approved", album.approved).put("categories", JSONArray(album.categories.toList()))
                    .put("defaultCover", Covers.defaultFor(album.id)).put("original", library.originalArtwork(album.id) != null)
                    .apply { library.coverChoice(album)?.let { put("cover", coverJson(it)) } }) }
            })
            .put("categories", JSONArray().apply {
                categories.flattened().forEach { (category, depth) -> put(JSONObject().put("id", category.id).put("name", category.name)
                    .put("parent", category.parentId ?: "").put("depth", depth).put("label", categories.label(category.id))
                    .put("defaultCover", Covers.defaultFor(category.id)).put("sort", category.sort.key)
                    .apply { library.coverChoice(category)?.let { put("cover", coverJson(it)) } }) }
            })
            .put("images", JSONArray(library.coverImages().map { it.name }))
            .put("builtInCovers", Covers.COUNT)
            .put("spotifyItems", SpotifySettings(context).approved.size)
            .toString()
    }

    private fun deviceJson() = JSONObject().put("maximumVolume", VolumeControl.storedMaximum(context))
        .put("version", runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty())
        .toString()

    private fun device(json: JSONObject?, output: OutputStream) {
        val maximum = json?.optInt("maximumVolume", -1)?.takeIf { it in 0..100 }
        if (maximum != null) VolumeControl.setMaximumFromAnyThread(context, maximum)
        ok(output, maximum != null)
    }

    /** Setup state plus the user's own playlists and albums with their approval and categories. */
    private fun spotifyJson(reload: Boolean): String {
        val settings = SpotifySettings(context)
        val signedIn = settings.clientId != null && Spotify.signedIn(context)
        if (signedIn && (reload || spotifyLibrary == null)) spotifyLibrary = awaitMain<List<SpotifyItem>?>(30_000) { done -> Spotify.library(context, done) }
        val approved = settings.approved
        val assigned = settings.categories()
        val names = settings.albumNames()
        val known = Spotify.known.value
        val loaded = spotifyLibrary.orEmpty()
        val items = (loaded + approved.filter { uri -> loaded.none { it.uri == uri } }.map { uri -> known[uri] ?: SpotifyItem(uri, uri, "", null, null) })
            .distinctBy { it.uri }
        val connection = when (val state = Spotify.connection.value) {
            SpotifyConnection.Off -> "off"
            SpotifyConnection.Connecting -> "connecting"
            SpotifyConnection.Connected -> "connected"
            is SpotifyConnection.Failed -> "failed:" + state.reason.name.lowercase(java.util.Locale.ROOT)
        }
        return JSONObject().put("clientId", settings.clientId ?: "").put("signedIn", signedIn).put("connection", connection)
            .put("libraryFailed", signedIn && spotifyLibrary == null)
            .put("redirectUri", SpotifySettings.REDIRECT_URI).put("packageName", context.packageName)
            .put("fingerprint", org.repod.app.spotify.signingFingerprint(context) ?: "")
            .put("items", JSONArray().apply {
                items.forEach { item ->
                    val parts = item.uri.split(':')
                    put(JSONObject().put("uri", item.uri).put("title", item.title).put("albumName", names[item.uri] ?: "")
                        .put("subtitle", item.subtitle ?: "")
                        .put("kind", parts.getOrNull(1) ?: "").put("released", item.releaseDate ?: "").put("approved", item.uri in approved)
                        .put("categories", JSONArray(assigned[item.uri].orEmpty().toList()))
                        .put("image", item.imageRef?.takeIf { it.startsWith("https://") } ?: "")
                        .put("link", if (parts.size == 3) "https://open.spotify.com/${parts[1]}/${parts[2]}" else "https://open.spotify.com/"))
                }
            }).toString()
    }

    private fun spotifyItem(json: JSONObject?, output: OutputStream) {
        val uri = json?.optString("uri")?.takeIf(SpotifySettings::isValidUri)
        if (uri == null) { ok(output, false); return }
        val settings = SpotifySettings(context)
        if (json.has("albumName")) {
            val name = json.opt("albumName") as? String
            ok(output, name != null && settings.setAlbumName(uri, name))
            return
        }
        if (json.has("approved")) {
            settings.setApproved(uri, json.getBoolean("approved"))
            if (json.getBoolean("approved")) onMain { Spotify.resolveApproved(context) }
        }
        val categories = json.optJSONArray("categories")?.let { array -> withAncestors((0 until array.length()).mapTo(HashSet(), array::getString)) }
        ok(output, categories == null || settings.setCategories(uri, categories))
    }

    /** Choosing a sub-category also files the item under its parents, as on the device. */
    private fun withAncestors(ids: Set<String>): Set<String> {
        val byId = library.categories().associateBy { it.id }
        val result = HashSet<String>()
        ids.forEach { start ->
            var id: String? = start
            var depth = 0
            while (id != null && id in byId && result.add(id) && depth++ < 64) id = byId[id]?.parentId
        }
        return result
    }

    private fun onMain(work: () -> Unit) { main.post(work) }

    /** Runs a callback-style call on the main thread and waits for its result on this worker thread. */
    private fun <T> awaitMain(timeoutMs: Long, call: (done: (T) -> Unit) -> Unit): T? {
        val latch = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference<T?>(null)
        main.post { call { value -> result.set(value); latch.countDown() } }
        return if (latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) result.get() else null
    }

    /** Spotify's official logo for the attribution on the page, converted unaltered from the app's vector. */
    private val spotifyLogo by lazy { vectorToSvg(org.repod.app.R.drawable.spotify_logo_white) }

    private fun vectorToSvg(resource: Int): ByteArray {
        val android = "http://schemas.android.com/apk/res/android"
        val svg = StringBuilder()
        val parser = context.resources.getXml(resource)
        try {
            while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "vector" -> svg.append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${parser.getAttributeFloatValue(android, "viewportWidth", 0f)} ${parser.getAttributeFloatValue(android, "viewportHeight", 0f)}">""")
                    "path" -> svg.append("""<path fill="#fff" d="${parser.getAttributeValue(android, "pathData").orEmpty().replace("\"", "")}"/>""")
                }
            }
        } finally { parser.close() }
        return svg.append("</svg>").toString().toByteArray()
    }

    private fun coverJson(choice: LibraryStore.CoverChoice) = when (choice) {
        is LibraryStore.CoverChoice.BuiltIn -> JSONObject().put("builtIn", choice.index)
        is LibraryStore.CoverChoice.Image -> JSONObject().put("image", choice.name)
        LibraryStore.CoverChoice.Original -> JSONObject().put("original", true)
    }

    /** The app's own VT323 file (fonts are stored uncompressed, so it opens like a raw resource). */
    @android.annotation.SuppressLint("ResourceType")
    private fun font() = context.resources.openRawResource(org.repod.app.R.font.vt323).use { it.readBytes() }

    private fun page() = context.assets.open("transfer/index.html").use { it.readBytes() }

    private fun readRequest(input: InputStream): Request? {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val byte = input.read()
            if (byte < 0) return null
            head.write(byte)
            last4 = (last4 shl 8) or byte
            if (last4 == 0x0d0a0d0a) break
            if (head.size() > 16_384) throw IllegalArgumentException("Header too large")
        }
        val lines = head.toString("ISO-8859-1").split("\r\n").filter { it.isNotEmpty() }
        val (method, target) = lines.first().split(' ').let { require(it.size >= 2); it[0] to it[1] }
        val headers = lines.drop(1).mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let {
            line.substring(0, it).trim().lowercase() to line.substring(it + 1).trim()
        } }.toMap()
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        return Request(method, path, query, headers, input)
    }

    private fun readExactly(input: InputStream, length: Int) = ByteArray(length).also { buffer ->
        var offset = 0
        while (offset < length) { val read = input.read(buffer, offset, length - offset); require(read > 0); offset += read }
    }

    private fun copyExactly(input: InputStream, output: OutputStream, length: Long) {
        val buffer = ByteArray(64 * 1024)
        var remaining = length
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            require(read > 0) { "Upload interrupted" }
            output.write(buffer, 0, read)
            remaining -= read
            lastActivity = android.os.SystemClock.elapsedRealtime()
        }
    }

    private fun respond(output: OutputStream, status: Int, type: String, body: String, extraHeaders: String = "") =
        respond(output, status, type, body.toByteArray(), extraHeaders)

    private fun respond(output: OutputStream, status: Int, type: String, body: ByteArray, extraHeaders: String = "") {
        val reason = mapOf(200 to "OK", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found",
            413 to "Payload Too Large", 415 to "Unsupported Media Type", 422 to "Unprocessable Entity", 507 to "Insufficient Storage")[status] ?: "Error"
        val cache = if (extraHeaders.startsWith("Cache-Control")) "" else "Cache-Control: no-store\r\n"
        output.write(("HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "${cache}X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n" +
            "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data: https://i.scdn.co https://*.scdn.co https://*.spotifycdn.com; font-src 'self'\r\n" +
            "Connection: close\r\n$extraHeaders\r\n").toByteArray())
        output.write(body)
        output.flush()
    }

    companion object {
        private val PORTS = listOf(8080, 8081, 8888, 0)
        private const val MAX_FILE = 2L * 1024 * 1024 * 1024
        private const val MAX_COVER = 10L * 1024 * 1024
        private const val MAX_JSON = 64L * 1024
        private const val MAX_BACKUP = 48L * 1024 * 1024

        /** Prefers the Wi-Fi interface's private IPv4 address, which is what other computers can reach. */
        fun localAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedByDescending { it.name.startsWith("wlan") }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()

        fun isLocal(address: InetAddress) = address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress ||
            (address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc)
    }
}

