package com.bbcast.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 设备授权：
 * - 二维码网址带配对码（?k=…，兼容旧 #k=…），扫码的设备用它换取设备令牌，直接可用；
 * - 手动输入地址的设备，在电视上弹窗由用户允许；
 * - 同一浏览器通过 clientId 原地更新旧记录，同一离线设备重新扫码也自动去重合并，避免列表无限膨胀；
 * - 网页的接口和实时连接都要带设备令牌（请求头、参数或 Cookie）；令牌和配对码不写进日志和诊断。
 */
object Auth {
    /** via：qr 扫码（默认允许安装），tv 电视上允许（访客默认仅遥控与输入，可在设置里开放安装） */
    data class Device(
        val token: String,
        val name: String,
        val via: String,
        val added: Long,
        val clientId: String = "",
        val lastIp: String = "",
        val canInstall: Boolean = true,
    )

    sealed class Approval {
        data class Allowed(val token: String) : Approval()
        /** reason 按网页的语言显示在网页上 */
        data class Refused(val reason: Msg) : Approval()
    }

    private lateinit var file: File
    private var pairingKey = ""
    private val devices = mutableListOf<Device>()
    private val random = SecureRandom()

    /** 同一时间只在电视上弹一个授权请求 */
    private var confirming = false
    /** IP → 被拒绝的时间，60 秒内不再弹窗 */
    private val refusedAt = HashMap<String, Long>()

    @Synchronized
    fun init(ctx: Context) {
        file = File(ctx.filesDir, "devices.json")
        if (file.exists()) {
            val o = JSONObject(file.readText())
            pairingKey = o.getString("pairingKey")
            val arr = o.getJSONArray("devices")
            for (i in 0 until arr.length()) {
                val d = arr.getJSONObject(i)
                // 0.13.0 及以前 via 存的是中文（用户数据迁移）
                val via = when (val v = d.getString("via")) { "扫码" -> "qr"; "电视允许" -> "tv"; else -> v }
                val name = d.getString("name").also { Privacy.note(it) }
                devices.add(Device(
                    d.getString("token"), name, via, d.getLong("added"),
                    d.optString("clientId", ""), d.optString("lastIp", ""),
                    d.optBoolean("canInstall", true),
                ))
            }
        } else {
            pairingKey = newSecret()
            save()
        }
    }

    @Synchronized
    fun pairingKey() = pairingKey

    @Synchronized
    fun devices(): List<Device> = devices.toList()

    @Synchronized
    fun device(token: String?): Device? = if (token == null) null else devices.firstOrNull { equal(it.token, token) }

    /** 扫码：配对码正确就登记为新设备（或更新同设备记录）并返回令牌，同时立即轮换新配对码使截屏旧码失效 */
    @Synchronized
    fun pairWithKey(key: String, name: String, clientId: String = "", ip: String = ""): String? {
        if (!equal(key, pairingKey)) return null
        pairingKey = newSecret()
        return add(name, "qr", clientId, ip)
    }

    /** 手动输入地址：在电视上弹窗，最多等 60 秒；请求方中途断开连接时弹窗自动关闭并释放锁 */
    suspend fun requestApproval(name: String, ip: String, clientId: String = ""): Approval {
        Privacy.note(name)
        synchronized(this) {
            val refused = refusedAt[ip]
            if (refused != null && System.currentTimeMillis() - refused < 60_000) return Approval.Refused(Msg(R.string.pair_refused_recently))
            if (confirming) return Approval.Refused(Msg(R.string.pair_busy))
            if (!BbAccessibilityService.canPrompt()) return Approval.Refused(Msg(R.string.pair_no_a11y))
            confirming = true
        }
        val allowed = try {
            val ctx = Lang.ctx(App.ctx, Lang.app(App.ctx))
            val icon = if (name.startsWith("Mac") || name.startsWith("Windows")) R.drawable.ic_mac else R.drawable.ic_phone
            BbAccessibilityService.showPrompt(icon, Ui.DARK, ctx.getString(R.string.pair_prompt, name), ip, ctx.getString(R.string.pair_allow))
        } finally {
            synchronized(this) { confirming = false }
        } ?: return Approval.Refused(Msg(R.string.pair_no_a11y))
        if (!allowed) synchronized(this) { refusedAt[ip] = System.currentTimeMillis() }
        Diag.log("授权请求：$name（$ip）${if (allowed) "已允许" else "未允许"}")
        return if (allowed) Approval.Allowed(add(name, "tv", clientId, ip)) else Approval.Refused(Msg(R.string.pair_denied))
    }

    @Synchronized
    fun setCanInstall(token: String, allow: Boolean) {
        val i = devices.indexOfFirst { it.token == token }
        if (i < 0 || devices[i].canInstall == allow) return
        devices[i] = devices[i].copy(canInstall = allow)
        save()
        Clients.broadcast()
        Diag.log("设备 ${devices[i].name} 安装权限：${if (allow) "允许" else "仅遥控与输入"}")
    }

    @Synchronized
    fun remove(token: String) {
        devices.removeAll { it.token == token }
        save()
        Clients.disconnect(token)
    }

    /** 重新生成二维码：旧二维码和所有已授权设备都失效 */
    @Synchronized
    fun regenerate() {
        pairingKey = newSecret()
        val tokens = devices.map { it.token }
        devices.clear()
        save()
        tokens.forEach { Clients.disconnect(it) }
        Diag.log("已重新生成二维码，所有设备需要重新授权")
    }

    /**
     * 唯一设备去重：
     * 1. 同 clientId 重新配对时直接替换旧记录；
     * 2. 无痕浏览等清空存储场景下，若同设备描述 + 同局域网 IP 的旧记录当前离线，也自动替换合并，避免同一手机重复堆积。
     */
    internal fun deduplicate(list: MutableList<Device>, name: String, clientId: String, ip: String, isOnline: (String) -> Boolean): List<String> {
        val dropped = ArrayList<String>()
        val it = list.iterator()
        while (it.hasNext()) {
            val d = it.next()
            val sameCid = clientId.isNotEmpty() && d.clientId == clientId
            val sameStaleDevice = ip.isNotEmpty() && d.name == name && d.lastIp == ip && !isOnline(d.token)
            if (sameCid || sameStaleDevice) {
                dropped.add(d.token)
                it.remove()
            }
        }
        return dropped
    }

    internal fun resolveCanInstall(via: String, prevAllow: Boolean?): Boolean = prevAllow ?: (via == "qr")

    @Synchronized
    private fun add(name: String, via: String, clientId: String, ip: String): String {
        Privacy.note(name)
        val cid = clientId.take(64).filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        // 若同设备曾手动改过权限，重连时沿用旧权限；全新设备扫码默认允许安装、手动允许默认仅遥控输入
        val prevAllow = devices.firstOrNull { cid.isNotEmpty() && it.clientId == cid }?.canInstall
        val replaced = deduplicate(devices, name, cid, ip) { Clients.online(it) }
        val token = newSecret()
        val canInstall = resolveCanInstall(via, prevAllow)
        devices.add(Device(token, name, via, System.currentTimeMillis(), cid, ip, canInstall))
        save()
        replaced.forEach { Clients.disconnect(it) }
        Diag.log("新设备已授权：$name（$via${if (replaced.isNotEmpty()) "，已合并 ${replaced.size} 条旧记录" else ""}）")
        return token
    }

    private fun save() {
        file.writeText(JSONObject()
            .put("pairingKey", pairingKey)
            .put("devices", JSONArray(devices.map {
                JSONObject().put("token", it.token).put("name", it.name).put("via", it.via).put("added", it.added)
                    .put("clientId", it.clientId).put("lastIp", it.lastIp).put("canInstall", it.canInstall)
            }))
            .toString())
    }

    private fun newSecret(): String = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** 比较密钥时不因第一个不同字符就提前返回，避免按耗时猜测 */
    private fun equal(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
}
