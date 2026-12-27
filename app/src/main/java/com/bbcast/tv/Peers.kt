package com.bbcast.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap

/**
 * 局域网里其他装了 BB Cast 的电视：用 NSD 把自己注册成 _bbcast._tcp，同时发现别的。
 * 网页的电视列表来自这里；选中别的电视时网页直接跳到那台电视的地址，不做跨设备转发。
 */
object Peers {
    data class Peer(val name: String, val host: String, val port: Int) {
        val url get() = "http://$host:$port/"
    }

    private const val TYPE = "_bbcast._tcp"
    private lateinit var nsd: NsdManager
    private var registration: NsdManager.RegistrationListener? = null
    private var advertised = ""

    @Volatile private var started = false

    /** 自己注册成功后的名字：重名时系统会改成“名字 (2)”，发现列表里按这个名字排除自己 */
    @Volatile private var myName = ""
    private val found = ConcurrentHashMap<String, Peer>()

    /** 别的电视，按名字排序 */
    fun list(): List<Peer> = found.values.filter { it.name != myName }.sortedBy { it.name }

    @Synchronized
    fun start(ctx: Context) {
        nsd = ctx.getSystemService(NsdManager::class.java)
        started = true
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
    }

    @Synchronized
    fun stop() {
        started = false
        try { nsd.stopServiceDiscovery(discovery) } catch (_: Exception) {}
        registration?.let { try { nsd.unregisterService(it) } catch (_: Exception) {} }
        registration = null
        advertised = ""
        myName = ""
        found.clear()
        queue.clear()
        resolving = null
    }

    /** 电视名或 IP 变了就重新注册；没有网络时不注册。服务每 2 秒检查一次时调用 */
    @Synchronized
    fun advertise(name: String, ip: String) {
        val key = "$name $ip"
        if (key == advertised) return
        advertised = key
        registration?.let { nsd.unregisterService(it) }
        registration = null
        if (ip.isEmpty()) return
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Privacy.note(info.serviceName)
                myName = info.serviceName
                Diag.result("局域网广播", "已注册 ${info.serviceName}（$ip）")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = Diag.result("局域网广播", "注册失败，错误码 $code")
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        registration = listener
        nsd.registerService(NsdServiceInfo().apply {
            serviceName = name
            serviceType = TYPE
            port = Net.PORT
        }, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private val discovery = object : NsdManager.DiscoveryListener {
        // 自己也会被发现；解析自己在模拟器上报错误码 0，直接跳过
        override fun onServiceFound(info: NsdServiceInfo) {
            if (info.serviceName != myName) resolve(info)
        }

        override fun onServiceLost(info: NsdServiceInfo) {
            if (found.remove(info.serviceName) != null) Diag.log("局域网里的电视离开：${info.serviceName}")
        }

        override fun onDiscoveryStarted(type: String) = Diag.result("局域网发现", "已开始")
        override fun onDiscoveryStopped(type: String) {}
        override fun onStartDiscoveryFailed(type: String, code: Int) = Diag.result("局域网发现", "启动失败，错误码 $code")
        override fun onStopDiscoveryFailed(type: String, code: Int) {}
    }

    // 同一时间只能解析一个，安卓 12 以下并发会报 FAILURE_ALREADY_ACTIVE（资料：kuilt#2408），所以排队
    private val queue = ArrayDeque<NsdServiceInfo>()
    /** 正在解析的电视名，没有在解析时为 null */
    private var resolving: String? = null

    /** 同一台电视会被报告不止一次（模拟器实测，第二次解析报错误码 0）：已经在列表里或在排队的不再解析 */
    @Synchronized
    private fun resolve(info: NsdServiceInfo) {
        val name = info.serviceName
        if (found.containsKey(name) || name == resolving || queue.any { it.serviceName == name }) return
        queue.addLast(info)
        next()
    }

    @Synchronized
    private fun next() {
        if (!started || resolving != null) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = info.serviceName
        @Suppress("DEPRECATION") // 安卓 14 起推荐 registerServiceInfoCallback；旧版仍使用 resolveService
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onServiceResolved(r: NsdServiceInfo) {
                if (!started) return
                Privacy.note(r.serviceName)
                // 网页按地址跳转，对方的 Host 校验只认 IPv4 局域网地址
                val host = r.host
                if (host is Inet4Address) {
                    if (found.put(r.serviceName, Peer(r.serviceName, host.hostAddress!!, r.port)) == null && r.serviceName != myName) {
                        Diag.log("发现局域网里的电视：${r.serviceName}（${host.hostAddress}:${r.port}）")
                    }
                } else {
                    Diag.log("局域网里的电视 ${r.serviceName} 只解析到 $host，不是 IPv4，跳过")
                }
                done()
            }

            override fun onResolveFailed(i: NsdServiceInfo, code: Int) {
                if (!started) return
                Diag.log("解析局域网里的电视 ${i.serviceName} 失败，错误码 $code")
                done()
            }
        })
    }

    @Synchronized
    private fun done() {
        resolving = null
        next()
    }
}
