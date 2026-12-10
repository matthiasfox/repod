package org.repod.app.transfer

import android.content.Context
import android.net.wifi.WifiManager
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal multicast DNS (RFC 6762) codec: rePod only ever answers "is <name>.local here?" with its
 * own Wi-Fi IPv4 address. It never queries other devices' records beyond its own name.
 */
object Mdns {
    const val TYPE_A = 1
    const val TYPE_ANY = 255
    private const val CLASS_IN = 1
    private const val CACHE_FLUSH = 0x8000

    data class Question(val name: String, val type: Int, val unicastResponse: Boolean)
    data class Message(val id: Int, val isResponse: Boolean, val questions: List<Question>, val answerNames: List<String>)

    fun parse(data: ByteArray, length: Int = data.size): Message? = try {
        val reader = Reader(data, length)
        val id = reader.u16(); val flags = reader.u16()
        val questions = reader.u16(); val answers = reader.u16(); reader.u16(); reader.u16()
        val parsedQuestions = (0 until questions).map {
            val name = reader.name(); val type = reader.u16(); val klass = reader.u16()
            Question(name, type, klass and 0x8000 != 0)
        }
        val answerNames = (0 until answers).map {
            val name = reader.name(); reader.u16(); reader.u16(); reader.u32(); reader.skip(reader.u16())
            name
        }
        Message(id, flags and 0x8000 != 0, parsedQuestions, answerNames)
    } catch (_: Exception) { null }

    /** Questions in [message] that ask for [host] (A or ANY). */
    fun asksFor(message: Message, host: String) = !message.isResponse &&
        message.questions.any { it.name.equals(host, ignoreCase = true) && (it.type == TYPE_A || it.type == TYPE_ANY) }

    /** An authoritative A answer; legacy unicast queries get their id and question echoed and no cache-flush bit. */
    fun answer(host: String, address: Inet4Address, ttl: Int = 120, legacyId: Int? = null): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(value: Int) { out.write(value ushr 8 and 0xff); out.write(value and 0xff) }
        u16(legacyId ?: 0); u16(0x8400); u16(if (legacyId != null) 1 else 0); u16(1); u16(0); u16(0)
        if (legacyId != null) { writeName(out, host); u16(TYPE_A); u16(CLASS_IN) }
        writeName(out, host); u16(TYPE_A); u16(if (legacyId != null) CLASS_IN else CLASS_IN or CACHE_FLUSH)
        u16(ttl ushr 16); u16(ttl and 0xffff); u16(4); out.write(address.address)
        return out.toByteArray()
    }

    fun query(host: String): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(value: Int) { out.write(value ushr 8 and 0xff); out.write(value and 0xff) }
        u16(0); u16(0); u16(1); u16(0); u16(0); u16(0)
        writeName(out, host); u16(TYPE_ANY); u16(CLASS_IN)
        return out.toByteArray()
    }

    private fun writeName(out: ByteArrayOutputStream, name: String) {
        name.trimEnd('.').split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            require(bytes.size in 1..63)
            out.write(bytes.size); out.write(bytes)
        }
        out.write(0)
    }

    private class Reader(val data: ByteArray, val length: Int) {
        var position = 0
        fun u8(): Int { require(position < length); return data[position++].toInt() and 0xff }
        fun u16() = (u8() shl 8) or u8()
        fun u32() = (u16().toLong() shl 16) or u16().toLong()
        fun skip(count: Int) { require(position + count <= length); position += count }
        fun name(): String {
            val labels = mutableListOf<String>()
            var offset = position
            var jumped = false
            var jumps = 0
            while (true) {
                require(offset < length)
                val size = data[offset].toInt() and 0xff
                when {
                    size == 0 -> { offset++; break }
                    size and 0xc0 == 0xc0 -> {
                        require(offset + 1 < length && ++jumps < 16)
                        val pointer = ((size and 0x3f) shl 8) or (data[offset + 1].toInt() and 0xff)
                        if (!jumped) position = offset + 2
                        jumped = true
                        offset = pointer
                    }
                    else -> {
                        require(offset + 1 + size <= length)
                        labels += String(data, offset + 1, size, Charsets.UTF_8)
                        offset += 1 + size
                    }
                }
            }
            if (!jumped) position = offset
            return labels.joinToString(".")
        }
    }
}

/**
 * Makes the transfer page reachable as "repod.local" while the transfer screen is open. Picks
 * "repod-2.local" and so on if another device already answers for the name. Everything stays on
 * the local network segment (224.0.0.251); it stops with the transfer server.
 */
class MdnsResponder(private val context: Context, private val address: Inet4Address) {
    private val running = AtomicBoolean(false)
    private var socket: MulticastSocket? = null
    private var lock: WifiManager.MulticastLock? = null
    @Volatile var host: String? = null
        private set

    /** Returns the claimed host name, or null if multicast is unavailable on this network. */
    fun start(): String? {
        if (running.get()) return host
        return try {
            val network = NetworkInterface.getByInetAddress(address) ?: return null
            lock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                ?.createMulticastLock("rePod-transfer")?.apply { setReferenceCounted(false); acquire() }
            val multicast = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(PORT))
                networkInterface = network
                timeToLive = 255
                joinGroup(InetSocketAddress(GROUP, PORT), network)
            }
            socket = multicast
            val claimed = claimName(multicast) ?: run { stop(); return null }
            host = claimed
            running.set(true)
            Thread({ serve(multicast, claimed) }, "rePod-mdns").apply { isDaemon = true }.start()
            repeat(2) { send(multicast, Mdns.answer(claimed, address)) }
            claimed
        } catch (_: Exception) { stop(); null }
    }

    fun stop() {
        val wasRunning = running.getAndSet(false)
        socket?.let { multicast ->
            host?.takeIf { wasRunning }?.let { runCatching { send(multicast, Mdns.answer(it, address, ttl = 0)) } }
            runCatching { multicast.close() }
        }
        socket = null
        host = null
        runCatching { lock?.release() }
        lock = null
    }

    /** Probing (RFC 6762 §8, simplified): a name someone else already answers for is skipped. */
    private fun claimName(multicast: MulticastSocket): String? {
        val buffer = ByteArray(1500)
        for (attempt in 1..9) {
            val candidate = if (attempt == 1) "repod.local" else "repod-$attempt.local"
            var taken = false
            multicast.soTimeout = 250
            repeat(3) {
                send(multicast, Mdns.query(candidate))
                val until = System.currentTimeMillis() + 250
                while (!taken && System.currentTimeMillis() < until) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { multicast.receive(packet) } catch (_: SocketTimeoutException) { break }
                    if (packet.address == address) continue
                    val message = Mdns.parse(packet.data, packet.length) ?: continue
                    if (message.isResponse && message.answerNames.any { it.equals(candidate, ignoreCase = true) }) taken = true
                }
            }
            if (!taken) return candidate
        }
        return null
    }

    private fun serve(multicast: MulticastSocket, name: String) {
        val buffer = ByteArray(1500)
        multicast.soTimeout = 0
        while (running.get()) {
            val packet = DatagramPacket(buffer, buffer.size)
            try { multicast.receive(packet) } catch (_: Exception) { if (running.get()) continue else break }
            if (!TransferServer.isLocal(packet.address)) continue
            val message = Mdns.parse(packet.data, packet.length) ?: continue
            if (!Mdns.asksFor(message, name)) continue
            runCatching {
                if (packet.port != PORT) {
                    // Legacy unicast resolver (for example a one-shot lookup tool): answer it directly.
                    val reply = Mdns.answer(name, address, ttl = 10, legacyId = message.id)
                    multicast.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                } else send(multicast, Mdns.answer(name, address))
            }
        }
    }

    private fun send(multicast: MulticastSocket, data: ByteArray) =
        multicast.send(DatagramPacket(data, data.size, InetSocketAddress(GROUP, PORT)))

    private companion object {
        const val PORT = 5353
        val GROUP: InetAddress = InetAddress.getByName("224.0.0.251")
    }
}
