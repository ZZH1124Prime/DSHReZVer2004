package io.github.dshrezver2004.phone

import computer.iroh.*
import kotlinx.coroutines.*
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** UniFFI's suspend/unsigned API is kept out of the Java transport and its callers. */
class IrohTransport : Closeable {
    companion object {
        @JvmStatic fun publicId(secret: ByteArray): String =
            SecretKey.fromBytes(secret).use { k -> k.`public`().use { id ->
                id.toBytes().joinToString("") { "%02x".format(it) }
            } }
    }
    private val closed = AtomicBoolean()
    private val owner = SupervisorJob()
    private var endpoint: Endpoint? = null
    private var connection: Connection? = null
    private var sender: SendStream? = null
    private var receiver: RecvStream? = null

    private fun <T> blocking(action: suspend () -> T): T {
        try { return runBlocking(owner) { action() } }
        catch (e: Exception) { throw IOException("QUIC stream unavailable", e) }
    }
    @Synchronized private fun <T: AutoCloseable> own(value: T, store: (T)->Unit) {
        if (closed.get()) { value.close(); throw IOException("Closed") }
        store(value)
    }
    fun connect(secret: ByteArray, server: String, addresses: List<String>, relay: String, local: Boolean) {
        blocking {
            withTimeout(8500) {
                val ep = EndpointBuilder().use { b ->
                    b.applyMinimal()
                    (if (relay.isEmpty()) RelayMode.disabled() else RelayMode.customFromUrls(listOf(relay))).use { b.relayMode(it) }
                    b.secretKey(secret)
                    if (local) { b.bindAddr("127.0.0.1:0"); b.bindAddr("[::1]:0") }
                    b.bind()
                }
                own(ep) { endpoint = it }
                val conn = EndpointId.fromString(server).use { id ->
                    EndpointAddr(id, relay.ifEmpty { null }, addresses).use { addr ->
                        ep.connect(addr, "dshrez/1".toByteArray())
                    }
                }
                own(conn) { connection = it }
                conn.openBi().use {
                    own(it.send()) { s -> sender = s }
                    own(it.recv()) { r -> receiver = r }
                }
            }
        }
    }
    fun receive(n: Int): ByteArray = blocking { receiver!!.read(n.toUInt()) }
    fun send(data: ByteArray) { blocking { withTimeout(20000) { sender!!.writeAll(data) } } }
    @Synchronized override fun close() {
        if (!closed.compareAndSet(false,true)) return
        owner.cancel()
        runCatching { connection?.close(0, byteArrayOf()) }
        receiver?.close(); sender?.close(); connection?.close()
        endpoint?.let { ep ->
            CoroutineScope(Dispatchers.IO).launch {
                try { withTimeoutOrNull(2500) { ep.shutdown() } }
                catch (_: Exception) {} finally { ep.close() }
            }
        }
    }
}
