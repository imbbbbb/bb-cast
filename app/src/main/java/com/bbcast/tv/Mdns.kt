package com.bbcast.tv

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import kotlin.concurrent.thread

/**
 * 极简局域网 mDNS（RFC 6762）响应器：把 bbcast.local 实时解析到电视当前的 IPv4 地址。
 * 手机和电脑收藏或添加到主屏幕为 http://bbcast.local:6688 后，路由器重新分配 IP 依然直达，零云端、零外部依赖。
 */
object Mdns {
    const val HOST = "bbcast.local"
    private const val GROUP = "224.0.0.251"
    private const val PORT = 5353
    private const val TYPE_A = 1
    private const val TYPE_ANY = 255

    internal data class Query(val qname: String, val qtype: Int, val unicast: Boolean)

    @Volatile var active = false
        private set

    @Volatile private var running = false
    private var socket: MulticastSocket? = null
    private var lock: WifiManager.MulticastLock? = null

    @Synchronized
    fun start(ctx: Context) {
        if (running) return
        running = true
        thread(name = "bbcast-mdns", isDaemon = true) {
            try {
                val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
                val ml = wm?.createMulticastLock("bbcast-mdns")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
                lock = ml
                val group = InetAddress.getByName(GROUP)
                val sock = MulticastSocket(PORT).apply {
                    reuseAddress = true
                    @Suppress("DEPRECATION")
                    joinGroup(group)
                }
                socket = sock
                active = true
                Diag.result("mDNS", "运行中（$HOST）")
                val buf = ByteArray(1500)
                while (running) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val queries = parseQueries(pkt.data, pkt.length)
                    val hit = queries.firstOrNull {
                        it.qname.equals(HOST, ignoreCase = true) && (it.qtype == TYPE_A || it.qtype == TYPE_ANY)
                    } ?: continue
                    val ip = Net.ip()
                    if (ip.isEmpty()) continue
                    val ipv4 = (InetAddress.getByName(ip) as? Inet4Address)?.address ?: continue
                    val resp = buildAResponse(HOST, ipv4)
                    val dstAddr = if (hit.unicast) pkt.address else group
                    val dstPort = if (hit.unicast) pkt.port else PORT
                    sock.send(DatagramPacket(resp, resp.size, dstAddr, dstPort))
                }
            } catch (e: Exception) {
                if (running) Diag.result("mDNS", "不可用：$e")
            } finally {
                active = false
            }
        }
    }

    @Synchronized
    fun stop() {
        running = false
        active = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        try { if (lock?.isHeld == true) lock?.release() } catch (_: Exception) {}
        lock = null
    }

    /** 解析标准 DNS 查询报文里的所有问题段（忽略响应报文与异常截断报文） */
    internal fun parseQueries(pkt: ByteArray, len: Int): List<Query> {
        if (len < 12) return emptyList()
        val flags = u16(pkt, 2)
        // QR = 1 是响应，Opcode != 0 非标准查询，均忽略
        if ((flags and 0xF800) != 0) return emptyList()
        val qdCount = u16(pkt, 4)
        if (qdCount == 0 || qdCount > 32) return emptyList()
        val out = ArrayList<Query>(qdCount)
        var pos = 12
        for (i in 0 until qdCount) {
            val parsed = readName(pkt, len, pos) ?: break
            pos = parsed.second
            if (pos + 4 > len) break
            val qtype = u16(pkt, pos)
            val qclass = u16(pkt, pos + 2)
            pos += 4
            out.add(Query(parsed.first, qtype, (qclass and 0x8000) != 0))
        }
        return out
    }

    private fun readName(pkt: ByteArray, len: Int, start: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var pos = start
        var endPos = -1
        var jumps = 0
        while (pos < len) {
            val b = pkt[pos].toInt() and 0xFF
            if (b == 0) {
                if (endPos < 0) endPos = pos + 1
                return sb.toString() to endPos
            }
            if ((b and 0xC0) == 0xC0) {
                if (pos + 1 >= len || ++jumps > 8) return null
                if (endPos < 0) endPos = pos + 2
                pos = ((b and 0x3F) shl 8) or (pkt[pos + 1].toInt() and 0xFF)
                continue
            }
            if ((b and 0xC0) != 0 || pos + 1 + b > len) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(pkt, pos + 1, b, Charsets.US_ASCII))
            pos += 1 + b
        }
        return null
    }

    /** 构造 RFC 6762 标准 mDNS A 记录响应报文（AA=1, QR=1, Cache-Flush=1） */
    internal fun buildAResponse(host: String, ipv4: ByteArray, ttl: Int = 120): ByteArray {
        require(ipv4.size == 4)
        val labels = host.trim('.').split('.')
        val nameLen = labels.sumOf { 1 + it.length } + 1
        val out = ByteArray(12 + nameLen + 14)
        // Header: ID=0, Flags=0x8400 (QR+AA), QDCOUNT=0, ANCOUNT=1
        out[2] = 0x84.toByte()
        out[7] = 1
        var p = 12
        for (l in labels) {
            val bytes = l.toByteArray(Charsets.US_ASCII)
            out[p++] = bytes.size.toByte()
            bytes.copyInto(out, p)
            p += bytes.size
        }
        out[p++] = 0
        // TYPE=A(1), CLASS=0x8001 (cache-flush + IN), TTL, RDLENGTH=4, RDATA
        out[p++] = 0; out[p++] = 1
        out[p++] = 0x80.toByte(); out[p++] = 1
        out[p++] = (ttl ushr 24).toByte()
        out[p++] = (ttl ushr 16).toByte()
        out[p++] = (ttl ushr 8).toByte()
        out[p++] = ttl.toByte()
        out[p++] = 0; out[p++] = 4
        ipv4.copyInto(out, p)
        return out
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
}
