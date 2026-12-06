package com.wallhaven.browser.util

import okhttp3.Dns
import java.net.Inet4Address
import java.net.InetAddress

/**
 * 优先解析 IPv4。
 *
 * 部分网络（尤其是模拟器、只有 IPv4 的代理/校园网、某些家用路由器）没有可用的 IPv6，
 * 但系统解析器会把 IPv6 地址排在前面，导致 OkHttp 先连 IPv6 超时，再也没机会试 IPv4。
 * 这里把 IPv4 排到前面，其它顺序保持不变。
 */
object PreferIpv4Dns : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        Dns.SYSTEM.lookup(hostname).sortedBy { address -> if (address is Inet4Address) 0 else 1 }
}
