package io.nekohasekai.sagernet.group

import io.nekohasekai.sagernet.fmt.ClashNodeFailure
import io.nekohasekai.sagernet.fmt.ClashNodeResult
import io.nekohasekai.sagernet.fmt.shadowsocks.ShadowsocksBean
import io.nekohasekai.sagernet.fmt.socks.SOCKSBean
import io.nekohasekai.sagernet.fmt.trojan.TrojanBean
import io.nekohasekai.sagernet.fmt.v2ray.VMessBean
import io.nekohasekai.sagernet.fmt.v2ray.parseV2RayNJson
import io.nekohasekai.sagernet.fmt.wireguard.WireGuardBean
import io.nekohasekai.sagernet.fmt.v2ray.toV2rayNJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// parseClash 是纯函数：节点与每个条目的结果都从返回值里取
class ClashParseTest {

    private fun parse(yaml: String) = parseClash(loadClashYaml(yaml))

    private fun failure(yaml: String): ClashNodeResult.Failed =
        parse(yaml).nodes.single() as ClashNodeResult.Failed

    @Test
    fun `VMess 的负 alterId 不能将节点转为 VLESS`() {
        val result = parse("""proxies:
            |  - {type: vmess, server: example.org, port: 443, alterId: -1}
            |  - {type: vmess, server: example.org, port: 443, alterId: 1}
            |  - {type: vless, server: example.org, port: 443}
            |""".trimMargin())
        val failure = result.nodes.first() as ClashNodeResult.Failed
        assertEquals(ClashNodeFailure.INVALID_VALUE, failure.failure)
        assertEquals("alterId", failure.path)
        assertEquals(listOf(false, true), result.beans.map { (it as VMessBean).isVLESS })
    }

    @Test
    fun `Clash VMess 接受 YAML 非负整数形式并拒绝越界值`() {
        fun yaml(value: String) = "proxies: [{type: vmess, server: a.example, port: 443, alterId: $value}]"
        for ((value, expected) in mapOf("0x0" to 0, "0X2a" to 42, "0o12" to 10, "012" to 10,
            "0b1_001" to 9, "+42" to 42, "0x7fff_ffff" to Int.MAX_VALUE)) {
            assertEquals(value, expected, (parse(yaml(value)).beans.single() as VMessBean).alterId)
        }
        for (value in listOf("-0x1", "0x80000000", "0x-1", "--1", "invalid")) {
            assertEquals(value, ClashNodeFailure.INVALID_VALUE, failure(yaml(value)).failure)
        }
    }

    @Test
    fun `Clash VMess H2 分享往返保留证书域名和 HTTP 主机`() {
        val node = "type: vmess, server: edge.example, port: 443, uuid: 00000000-0000-0000-0000-000000000001, " +
            "tls: true, network: h2, h2-opts: {host: [origin.example]}"
        for (sni in listOf("", "cert.example")) {
            val servername = if (sni.isEmpty()) "" else ", servername: $sni"
            val bean = parse("proxies: [{$node$servername}]").beans.single() as VMessBean
            assertEquals(sni, bean.sni)
            val shared = parseV2RayNJson(bean.toV2rayNJson())
            assertEquals(sni.ifEmpty { bean.serverAddress }, shared.sni)
            assertEquals("origin.example", shared.host)
        }
    }

    @Test
    fun `SNI 与 ALPN 按协议传输取值，HTTP 多路径不能静默截断`() {
        val source = "type: vmess, server: a.example, port: 443, tls: true"
        for (keys in listOf("sni: other.example, servername: tls.example", "servername: tls.example, sni: other.example")) {
            val bean = parse("proxies: [{$source, $keys, network: ws, alpn: [h2]}]").beans.single() as VMessBean
            assertEquals("tls.example", bean.sni)
            assertEquals("http/1.1", bean.alpn)
        }
        val error = failure("proxies: [{type: vmess, server: a.example, port: 80, network: http, http-opts: {path: [/a, /b]}}]")
        assertEquals(ClashNodeFailure.MULTIPLE_HTTP_PATHS, error.failure)
        assertEquals("http-opts.path", error.path)
    }

    @Test
    fun `各条目按顺序给出结果，导入的节点补过默认值`() {
        val result = parse(
            """
            proxies:
              - {name: a, type: ss, server: ss.example.com, port: 8388, cipher: aes-128-gcm, password: pw-placeholder-1}
              - {name: b, type: snell, server: snell.example.com, port: 443}
              - {name: c, type: trojan, server: trojan.example.com, port: 443, password: pw-placeholder-2}
            """.trimIndent()
        )
        assertEquals(2, result.beans.size)
        val ss = result.beans[0] as ShadowsocksBean
        assertEquals("ss.example.com", ss.serverAddress)
        assertEquals(8388, ss.serverPort)
        assertEquals("aes-128-gcm", ss.method)
        assertEquals("", ss.plugin)
        val trojan = result.beans[1] as TrojanBean
        assertEquals("tls", trojan.security)
        assertEquals("tcp", trojan.type)

        assertEquals(listOf(0, 1, 2), result.nodes.map { it.index })
        assertTrue(result.nodes[0] is ClashNodeResult.Imported)
        val unknown = result.nodes[1] as ClashNodeResult.UnknownType
        assertEquals("snell", unknown.type)
        assertTrue(result.nodes[2] is ClashNodeResult.Imported)
    }

    @Test
    fun `没有 proxies 列表时抛专用异常`() {
        assertThrows(ClashNoProxiesException::class.java) { parse("proxies: none") }
        assertThrows(ClashNoProxiesException::class.java) { parse("proxy-groups: []\nproxies:") }
    }

    @Test
    fun `全部条目被跳过时返回零个节点和全部结果`() {
        val result = parse(
            """
            proxies:
              - "ss://placeholder"
              - {name: x, type: vmess, port: 443, uuid: 00000000-0000-0000-0000-000000000001}
              - {name: y, type: ssr, server: ssr.example.com, port: 443}
            """.trimIndent()
        )
        assertTrue(result.beans.isEmpty())
        assertEquals(ClashNodeFailure.ENTRY_NOT_MAP, (result.nodes[0] as ClashNodeResult.Failed).failure)
        assertEquals(ClashNodeFailure.MISSING_SERVER, (result.nodes[1] as ClashNodeResult.Failed).failure)
        assertTrue(result.nodes[2] is ClashNodeResult.UnknownType)
    }

    @Test
    fun `已知类型的失败原因来自封闭集合`() {
        assertEquals(
            ClashNodeFailure.MISSING_TYPE,
            failure("proxies:\n  - {name: a, server: a.example.com, port: 1}").failure,
        )
        assertEquals(
            ClashNodeFailure.MISSING_PORT,
            failure("proxies:\n  - {name: a, type: vless, server: a.example.com}").failure,
        )
        assertEquals(
            ClashNodeFailure.INVALID_PORT,
            failure("proxies:\n  - {name: a, type: vless, server: a.example.com, port: p-placeholder}").failure,
        )
        assertEquals(
            ClashNodeFailure.INVALID_PORT,
            failure("proxies:\n  - {name: a, type: socks5, server: a.example.com, port: 70000}").failure,
        )
        assertEquals(
            ClashNodeFailure.MISSING_SERVER,
            failure("proxies:\n  - {name: a, type: anytls, port: 443, password: pw-placeholder}").failure,
        )
        assertEquals(
            ClashNodeFailure.MISSING_PORT,
            failure("proxies:\n  - {name: a, type: hysteria2, server: h.example.com}").failure,
        )
        assertEquals(
            ClashNodeFailure.INVALID_PORT,
            failure("proxies:\n  - {name: a, type: hysteria2, server: h.example.com, port: 443, ports: 9-1}").failure,
        )
    }

    @Test
    fun `原有拒绝照旧：传输方式、SS 插件、TUIC v4`() {
        val transport = failure("proxies:\n  - {name: a, type: vmess, server: v.example.com, port: 443, network: kcp}")
        assertEquals(ClashNodeFailure.UNSUPPORTED_TRANSPORT, transport.failure)
        assertEquals("network", transport.path)
        assertEquals("kcp", transport.shownValue)

        val plugin = failure(
            "proxies:\n  - {name: a, type: ss, server: s.example.com, port: 1, cipher: aes-128-gcm, plugin: shadow-tls}"
        )
        assertEquals(ClashNodeFailure.UNSUPPORTED_SS_PLUGIN, plugin.failure)
        assertEquals("unsupported shadowsocks plugin at plugin = shadow-tls", plugin.description)

        val tuic = failure("proxies:\n  - {name: a, type: tuic, server: t.example.com, port: 443, token: tk-placeholder}")
        assertEquals(ClashNodeFailure.TUIC_V4, tuic.failure)
        assertFalse(tuic.description.contains("tk-placeholder"))
    }

    @Test
    fun `兜底原因只带异常类名，不带值`() {
        val failed = failure(
            "proxies:\n  - {name: a, type: socks5, server: s.example.com, port: secret-port-placeholder}"
        )
        assertFalse(failed.description.contains("secret-port-placeholder"))
    }

    @Test
    fun `封闭集合以外的异常记 OTHER，只带异常类名`() {
        // 正常输入到不了兜底：用一个读 server 时抛异常的 map，异常消息里带着用户的值
        val entry = object : LinkedHashMap<String, Any?>() {
            override fun get(key: String): Any? =
                if (key == "server") throw IllegalStateException("secret-zq41") else super.get(key)
        }.apply {
            put("name", "a")
            put("type", "socks5")
            put("server", "s.example.com")
            put("port", "1080")
        }
        val failed = parseClash(mapOf("proxies" to listOf(entry))).nodes.single() as ClashNodeResult.Failed
        assertEquals(ClashNodeFailure.OTHER, failed.failure)
        assertEquals("IllegalStateException", failed.detail)
        assertEquals("parse error (IllegalStateException)", failed.description)
        assertFalse(failed.description.contains("zq41"))
    }

    @Test
    fun `socks5 与 vmess 基本字段`() {
        val result = parse(
            """
            proxies:
              - {name: s, type: socks5, server: 192.0.2.1, port: 1080, username: user-placeholder, password: pw-placeholder}
              - {name: v, type: vmess, server: v.example.com, port: 443, uuid: 00000000-0000-0000-0000-000000000002, alterId: 0, cipher: auto, tls: true, servername: sni.example.com}
            """.trimIndent()
        )
        val socks = result.beans[0] as SOCKSBean
        assertEquals("192.0.2.1", socks.serverAddress)
        assertEquals("user-placeholder", socks.username)
        val vmess = result.beans[1] as VMessBean
        assertEquals("tls", vmess.security)
        assertEquals("sni.example.com", vmess.sni)
        assertEquals("auto", vmess.encryption)
    }

    private fun v2rayType(vararg entries: String): String {
        val node = entries.joinToString(", ", prefix = "{name: a, type: vmess, server: v.example.com, port: 443, uuid: 00000000-0000-0000-0000-000000000003, ", postfix = "}")
        return (parse("proxies:\n  - $node").beans.single() as VMessBean).type
    }

    @Test
    fun `ws-opts 的 HTTP upgrade 与键顺序无关`() {
        val upgrade = "ws-opts: {v2ray-http-upgrade: true, path: /up}"
        assertEquals("httpupgrade", v2rayType("network: ws", upgrade))
        assertEquals("httpupgrade", v2rayType(upgrade, "network: ws"))
    }

    // 2026-12-31 真机：WARP 面板订阅 151 项 0 导入（87 类型不支持 + 64 解析失败）。
    // 64 项是 peers 嵌套写法，顶层没有 server/port；87 项是核心不支持的 masque，保持不支持
    @Test
    fun `Clash WireGuard peers 嵌套写法导入对端字段`() {
        val result = parse(
            """proxies:
            |  - name: WARP
            |    type: wireguard
            |    ip: 172.16.0.2
            |    ipv6: 2606:4700:110::2/128
            |    private-key: pk-placeholder
            |    mtu: 1280
            |    udp: true
            |    peers:
            |      - server: 162.159.192.1
            |        port: 2408
            |        public-key: pub-placeholder
            |        reserved: [12, 34, 56]
            |        allowed-ips: [0.0.0.0/0, "::/0"]
            |  - {name: M, type: masque, server: 162.159.198.1, port: 443}
            |""".trimMargin()
        )
        val bean = result.beans.single() as WireGuardBean
        assertEquals("162.159.192.1", bean.serverAddress)
        assertEquals(2408, bean.serverPort)
        assertEquals("pub-placeholder", bean.peerPublicKey)
        assertEquals("12,34,56", bean.reserved)
        assertEquals("0.0.0.0/0,::/0", bean.peerAllowedIps)
        assertEquals("172.16.0.2/32\n2606:4700:110::2/128", bean.localAddress)
        assertTrue(result.nodes[1] is ClashNodeResult.UnknownType)
    }

    @Test
    fun `Clash WireGuard 面板变体 reserved 与端点写法`() {
        fun wg(extra: String): WireGuardBean = parse(
            "proxies: [{name: w, type: wg, private-key: pk-placeholder, public-key: pub-placeholder, $extra}]"
        ).beans.single() as WireGuardBean
        // reserved 字符串变体
        assertEquals("1,2,3", wg("server: 192.0.2.1, port: 2408, reserved: '1 2 3'").reserved)
        assertEquals("1,2,3", wg("server: 192.0.2.1, port: 2408, reserved: '1;2;3'").reserved)
        assertEquals("1,2,3", wg("server: 192.0.2.1, port: 2408, reserved: '[1, 2, 3]'").reserved)
        // endpoint 与 server 自带端口
        assertEquals(2408, wg("endpoint: 192.0.2.1:2408").serverPort)
        val inline = wg("server: 192.0.2.1:2408")
        assertEquals("192.0.2.1", inline.serverAddress)
        assertEquals(2408, inline.serverPort)
        // preshared-key 拼法与 ip 列表
        val bean = wg("server: 192.0.2.1, port: 2408, preshared-key: psk-placeholder, ip: [172.16.0.2, 172.16.0.3/32]")
        assertEquals("psk-placeholder", bean.peerPreSharedKey)
        assertEquals("172.16.0.2/32\n172.16.0.3/32", bean.localAddress)
    }

    @Test
    fun `HTTP upgrade 只在 network 为 ws 时生效`() {
        val upgrade = "ws-opts: {v2ray-http-upgrade: true}"
        assertEquals("grpc", v2rayType("network: grpc", upgrade))
        assertEquals("grpc", v2rayType(upgrade, "network: grpc"))
        assertEquals("tcp", v2rayType(upgrade))
        assertEquals("ws", v2rayType("network: ws", "ws-opts: {v2ray-http-upgrade: false}"))
    }
}
