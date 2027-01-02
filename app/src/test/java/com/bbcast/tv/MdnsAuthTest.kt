package com.bbcast.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** mDNS 报文解析/构造与唯一设备去重逻辑单元测试 */
class MdnsAuthTest {
    private fun queryPacket(host: String, qtype: Int, unicast: Boolean = false): ByteArray {
        val labels = host.split('.')
        val nameLen = labels.sumOf { 1 + it.length } + 1
        val pkt = ByteArray(12 + nameLen + 4)
        pkt[5] = 1 // QDCOUNT = 1
        var p = 12
        for (l in labels) {
            pkt[p++] = l.length.toByte()
            l.toByteArray(Charsets.US_ASCII).copyInto(pkt, p)
            p += l.length
        }
        pkt[p++] = 0
        pkt[p++] = (qtype ushr 8).toByte()
        pkt[p++] = qtype.toByte()
        val qclass = if (unicast) 0x8001 else 0x0001
        pkt[p++] = (qclass ushr 8).toByte()
        pkt[p] = qclass.toByte()
        return pkt
    }

    @Test
    fun parsesMdnsQueryAndBuildsAResponse() {
        val q = queryPacket("bbcast.local", 1, unicast = true)
        val parsed = Mdns.parseQueries(q, q.size)
        assertEquals(1, parsed.size)
        assertEquals("bbcast.local", parsed[0].qname)
        assertEquals(1, parsed[0].qtype)
        assertTrue(parsed[0].unicast)

        // 响应报文（QR=1）与截断报文一律忽略
        val resp = Mdns.buildAResponse("bbcast.local", byteArrayOf(192.toByte(), 168.toByte(), 50, 127))
        assertTrue(Mdns.parseQueries(resp, resp.size).isEmpty())
        assertTrue(Mdns.parseQueries(ByteArray(5), 5).isEmpty())

        // 验证响应末尾的 4 字节 IPv4 地址与 header QR+AA 标志
        assertEquals(0x84.toByte(), resp[2])
        assertEquals(1.toByte(), resp[7])
        assertArrayEquals(byteArrayOf(192.toByte(), 168.toByte(), 50, 127), resp.copyOfRange(resp.size - 4, resp.size))
    }

    @Test
    fun deduplicatesSameClientIdAndStaleOfflineDevice() {
        val list = mutableListOf(
            Auth.Device("t1", "iPhone · Safari", "qr", 100L, clientId = "cid-a", lastIp = "192.168.50.10"),
            Auth.Device("t2", "iPhone · Safari", "qr", 200L, clientId = "cid-b", lastIp = "192.168.50.20"),
            Auth.Device("t3", "Mac · Chrome", "tv", 300L, clientId = "cid-c", lastIp = "192.168.50.10"),
        )

        // 同 clientId 重新配对 -> 精准替换 t1，不动另一台 iPhone (t2) 和同 IP 的 Mac (t3)
        val dropped1 = Auth.deduplicate(list, "iPhone · Safari", "cid-a", "192.168.50.99") { it == "t1" }
        assertEquals(listOf("t1"), dropped1)
        assertEquals(listOf("t2", "t3"), list.map { it.token })

        // 无痕模式清空 clientId，但同设备名 + 同 IP 且旧记录已离线 -> 合并替换 t2
        val dropped2 = Auth.deduplicate(list, "iPhone · Safari", "", "192.168.50.20") { false }
        assertEquals(listOf("t2"), dropped2)
        assertEquals(listOf("t3"), list.map { it.token })

        // 若同设备名 + 同 IP 的旧记录当前仍在线，且无 clientId 匹配，不误踢在线设备
        val dropped3 = Auth.deduplicate(list, "Mac · Chrome", "", "192.168.50.10") { true }
        assertTrue(dropped3.isEmpty())
        assertEquals(listOf("t3"), list.map { it.token })
        assertFalse(dropped3.contains("t3"))
    }

    @Test
    fun picksFallbackPortsInOrderWhenPrimaryIsBusy() {
        assertEquals(6688, Net.pickPort { true })
        assertEquals(8866, Net.pickPort { it != 6688 })
        assertEquals(8888, Net.pickPort { it != 6688 && it != 8866 })
        assertEquals(6666, Net.pickPort { it == 6666 })
        assertEquals(null, Net.pickPort { false })
        // 粘性端口优先
        assertEquals(listOf(8866, 6688, 8888, 6666), Net.candidatePorts(8866))
        assertEquals(listOf(6688, 8866, 8888, 6666), Net.candidatePorts(9999))
    }

    @Test
    fun validatesBrowserOrigins() {
        val ips = listOf("192.168.50.127")
        assertTrue(ServerService.allowedOrigin(null, ips))
        assertTrue(ServerService.allowedOrigin("http://192.168.50.127:6688", ips))
        assertTrue(ServerService.allowedOrigin("http://bbcast.local:6688", ips))
        assertTrue(ServerService.allowedOrigin("http://localhost:16688", ips))
        assertFalse(ServerService.allowedOrigin("https://evil.example.com", ips))
        assertFalse(ServerService.allowedOrigin("javascript://192.168.50.127", ips))
    }

    @Test
    fun resolvesGuestInstallPermissionDefaults() {
        assertTrue(Auth.resolveCanInstall("qr", null))
        assertFalse(Auth.resolveCanInstall("tv", null))
        assertTrue(Auth.resolveCanInstall("tv", true))
        assertFalse(Auth.resolveCanInstall("qr", false))
    }

    @Test
    fun filtersImplicitKeyboardShowWhenExplicitOnlyEnabled() {
        // InputMethod.SHOW_EXPLICIT == 1
        assertFalse(BbIme.shouldShowInputView(flags = 0, explicitOnly = true))
        assertTrue(BbIme.shouldShowInputView(flags = 1, explicitOnly = true))
        assertTrue(BbIme.shouldShowInputView(flags = 0, explicitOnly = false))
        assertTrue(BbIme.shouldShowInputView(flags = 1, explicitOnly = false))
    }
}
