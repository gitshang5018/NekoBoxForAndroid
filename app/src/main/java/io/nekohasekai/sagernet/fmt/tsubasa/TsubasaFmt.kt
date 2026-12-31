package io.nekohasekai.sagernet.fmt.tsubasa

import io.nekohasekai.sagernet.fmt.ExternalDialTarget
import io.nekohasekai.sagernet.fmt.dialAddress
import io.nekohasekai.sagernet.fmt.dialPort
import io.nekohasekai.sagernet.ktx.linkBuilder
import io.nekohasekai.sagernet.ktx.toLink
import io.nekohasekai.sagernet.ktx.urlSafe
import io.nekohasekai.sagernet.ktx.withHttpScheme
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// tsubasa://PASSWORD@host:port?obfs=tls#Main
// 字段与校验照上游 AFK-in-RL/tsubasa subscribe.ParseURI（v314.03）：
// transport=udp|faketcp|faketcp-auto（旧 tcp 按 udp，look=tls 改 quic）、
// obfs=none|tls、look=quic|tls 与 transport 的搭配、look 与 obfs 不能同时有。
// 错误信息不引用链接本身（里面有密码）。
fun parseTsubasa(url: String): TsubasaBean {
    val link = url.withHttpScheme().toHttpUrlOrNull() ?: error("invalid tsubasa link")
    return TsubasaBean().apply {
        name = link.fragment
        serverAddress = link.host
        serverPort = link.port
        password = if (link.password.isEmpty()) link.username
        else link.username + ":" + link.password

        transport = (link.queryParameter("transport") ?: "").lowercase()
        obfs = (link.queryParameter("obfs") ?: "").lowercase()
        sni = link.queryParameter("sni") ?: ""
        look = (link.queryParameter("look") ?: "").lowercase()
        hello = (link.queryParameter("hello") ?: "").lowercase()
        via = link.queryParameter("via") ?: ""
        ip = link.queryParameter("ip") ?: ""
        also = link.queryParameter("also") ?: ""
        ports = link.queryParameter("ports") ?: ""

        if (transport.isEmpty()) transport = "udp"
        if (transport == "tcp") {
            transport = "udp"
            if (look == "tls") look = "quic"
        }
        if (look.isEmpty()) sni = ""
        require(transport in setOf("udp", "faketcp", "faketcp-auto")) {
            "tsubasa: bad transport"
        }
        require(obfs in setOf("", "none", "tls")) { "tsubasa: bad obfs" }
        when (look) {
            "" -> Unit
            "quic", "tls" -> {
                val transports = if (look == "quic") setOf("udp", "faketcp-auto") else setOf("faketcp")
                require(transport in transports) { "tsubasa: look does not fit transport" }
                require(obfs.isEmpty() || obfs == "none") {
                    "tsubasa: look takes the obfuscation's place; the link has both"
                }
            }
            else -> error("tsubasa: bad look")
        }
        if (also.isNotEmpty() || ports.isNotEmpty()) {
            require((transport == "udp" || transport == "faketcp-auto") && via.isEmpty()) {
                "tsubasa: also/ports are further ways over UDP, not beside via"
            }
        }
        if (name.isNullOrEmpty()) name = "$serverAddress:$serverPort"
    }
}

fun TsubasaBean.toUri(): String {
    return linkBuilder()
        .username(password.urlSafe())
        .host(serverAddress)
        .port(serverPort)
        .apply {
            if (name.isNotBlank()) encodedFragment(name.urlSafe())
            if (transport.isNotEmpty() && transport != "udp") {
                addQueryParameter("transport", transport)
            }
            if (obfs.isNotEmpty() && obfs != "none") addQueryParameter("obfs", obfs)
            if (sni.isNotEmpty()) addQueryParameter("sni", sni)
            if (look.isNotEmpty()) addQueryParameter("look", look)
            if (hello.isNotEmpty()) addQueryParameter("hello", hello)
            if (via.isNotEmpty()) addQueryParameter("via", via)
            if (ip.isNotEmpty()) addQueryParameter("ip", ip)
            if (also.isNotEmpty()) addQueryParameter("also", also)
            if (ports.isNotEmpty()) addQueryParameter("ports", ports)
        }
        .toLink("tsubasa")
}

private fun tomlString(value: String): String = buildString {
    append('"')
    for (c in value) {
        when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04X".format(c.code)) else append(c)
        }
    }
    append('"')
}

// 隧道内地址：链接 ip= 是主机地址就用它；是网段（多客户端共用，如
// 10.9.0.0/24）就按服务器地址哈希在网段内确定性挑一个主机地址
// （避开网络地址、服务端 .1 与低号段；yamabiko 拒绝把网段本身当
// tun-addr）。无 ip= 或只有 IPv6 段时按默认网段 10.9.0.0/24 同法挑。
private fun TsubasaBean.tunAddr(): String {
    var raw = ""
    for (part in ip.split(",")) {
        val seg = part.trim()
        if (seg.isEmpty()) continue
        val addr = seg.substringBefore("/")
        val bits = seg.substringAfter("/", "24").toIntOrNull() ?: 24
        val octets = addr.split(".").map { it.toIntOrNull() }
        if (octets.size != 4 || octets.any { it == null || it !in 0..255 }) continue
        raw = seg
        val base = octets.fold(0L) { acc, o -> (acc shl 8) or o!!.toLong() }
        if (bits >= 31) return "$addr/$bits"
        val size = 1L shl (32 - bits)
        val masked = base and (0xFFFFFFFFL shl (32 - bits))
        if (base != masked) return "$addr/$bits" // 主机地址原样用
        var hash = -3750763034362895579L // FNV-1a 64 offset basis
        for (c in "$serverAddress:$serverPort") {
            hash = (hash xor c.code.toLong()) * 1099511628211L
        }
        val offset = if (size > 128) {
            64 + (hash ushr 1) % (size - 66)
        } else if (size > 2) {
            1 + (hash ushr 1) % (size - 2)
        } else {
            1
        }
        val picked = masked + offset
        val dotted = (24 downTo 0 step 8).joinToString(".") { ((picked shr it) and 0xFF).toString() }
        return "$dotted/$bits"
    }
    if (raw.isEmpty()) {
        val copy = TsubasaBean().apply {
            serverAddress = this@tunAddr.serverAddress
            serverPort = this@tunAddr.serverPort
            ip = "10.9.0.0/24"
        }
        return copy.tunAddr()
    }
    error("tsubasa: bad ip segment")
}

// yamabiko 核心的代理模式配置（socks-listen）：只跑当前节点，
// TCP 走 streams（服务端需 tsubasa-tun -streams，没开时核心自动退回 packets）。
// socks 模式不支持 nodes 链接列表（核心直接拒绝启动），必须用 legacy
// 配置（server/transport/obfs/look/tun-addr），密码经 TSUBASA_PASSWORD
// 环境变量传入、不写配置文件（见 ProtocolHandlers 的 launch）。
// faketcp 在 Android 上需要 root 原始套接字，不支持，明确报错不假连接；
// faketcp-auto 降为 udp（服务端 -transport auto 时也接受 UDP），不能把
// faketcp-auto 原样交给核心——它会尝试切到 fake-TCP，raw socket 在
// Android 上开不了。via 在 socks 模式无对应表达，明确报错；also/ports
// 经映射时去掉（拨出去会进 TUN 回环，只留映射这一条路），直连时 ports
// 写 server-ports、also 无表达同样报错。hello=browser 在 legacy 配置里
// 无对应键，有损忽略。
fun TsubasaBean.buildTsubasaConfig(port: Int, target: ExternalDialTarget): String {
    require(transport != "faketcp") {
        "tsubasa faketcp transport needs root raw sockets and is not supported on Android"
    }
    require(via.isEmpty()) {
        "tsubasa via (middle relay) is not supported in socks mode"
    }
    val mapped = target is ExternalDialTarget.Mapped
    if (!mapped) {
        require(also.isEmpty()) {
            "tsubasa also (further ways) is not supported in socks mode"
        }
    }
    val dialHost = target.dialAddress(this) ?: serverAddress
    val server = if (dialHost.contains(":")) {
        "[$dialHost]:${target.dialPort(this)}"
    } else {
        "$dialHost:${target.dialPort(this)}"
    }
    return buildString {
        appendLine("# generated by NekoBox; yamabiko core (AFK-in-RL), PolyForm Noncommercial")
        appendLine("mode = \"proxy\"")
        appendLine("socks-listen = ${tomlString("127.0.0.1:$port")}")
        appendLine("server = ${tomlString(server)}")
        appendLine("transport = \"udp\"")
        appendLine("tun-addr = ${tomlString(tunAddr())}")
        // 不开控制面：默认会在工作目录建 unix socket，Android 上目录不可写
        appendLine("control = \"\"")
        if (look.isNotEmpty()) {
            appendLine("look = ${tomlString(look)}")
            if (sni.isNotEmpty()) appendLine("look-name = ${tomlString(sni)}")
        }
        if (!mapped && ports.isNotEmpty()) {
            val list = ports.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            appendLine("server-ports = [${list.joinToString(", ")}]")
        }
        appendLine()
        appendLine("[fec]")
        appendLine("enabled = true")
        appendLine()
        appendLine("[obfs]")
        appendLine("enabled = ${look.isEmpty() && obfs.isNotEmpty() && obfs != "none"}")
        appendLine()
        appendLine("[streams]")
        appendLine("tcp = true")
        appendLine("udp = false")
    }
}
