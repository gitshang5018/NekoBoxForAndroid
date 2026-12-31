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

// 节点渲染回 tsubasa:// 链接（给 yamabiko 配置的 nodes 用）；
// serverOverride 非空时换服务器地址（经映射拨本机映射入站，防回环）。
// also/ports 是直达服务器的其它路径，经映射时拨出去会进 TUN 回环，映射时去掉，
// 只留映射这一条路（有损，日志由调用方记）。
fun TsubasaBean.nodeLink(serverOverride: String?): String {
    val copy = TsubasaBean().apply {
        name = this@nodeLink.name
        password = this@nodeLink.password
        transport = this@nodeLink.transport
        obfs = this@nodeLink.obfs
        sni = this@nodeLink.sni
        look = this@nodeLink.look
        hello = this@nodeLink.hello
        via = this@nodeLink.via
        ip = this@nodeLink.ip
        if (serverOverride == null) {
            serverAddress = this@nodeLink.serverAddress
            serverPort = this@nodeLink.serverPort
            also = this@nodeLink.also
            ports = this@nodeLink.ports
        } else {
            serverAddress = serverOverride.substringBeforeLast(':')
            serverPort = serverOverride.substringAfterLast(':').toInt()
            also = ""
            ports = ""
        }
    }
    return copy.toUri()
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

// yamabiko 核心的代理模式配置（socks-listen）：只跑当前节点，
// TCP 走 streams（服务端需 tsubasa-tun -streams，没开时核心自动退回 packets）。
// faketcp 在 Android 上需要 root 原始套接字，不支持，明确报错不假连接；
// faketcp-auto 退回 udp（服务端 auto 时也接受 UDP）。
fun TsubasaBean.buildTsubasaConfig(port: Int, target: ExternalDialTarget): String {
    require(transport != "faketcp") {
        "tsubasa faketcp transport needs root raw sockets and is not supported on Android"
    }
    val mapped = target is ExternalDialTarget.Mapped
    val server = if (mapped) "${target.dialAddress(this)}:${target.dialPort(this)}" else null
    val link = nodeLink(server)
    return buildString {
        appendLine("# generated by NekoBox; yamabiko core (AFK-in-RL), PolyForm Noncommercial")
        appendLine("nodes = [${tomlString(link)}]")
        appendLine("socks-listen = ${tomlString("127.0.0.1:$port")}")
        appendLine("mode = \"proxy\"")
        if (ip.isNotEmpty()) appendLine("tun-addr = ${tomlString(ip)}")
        appendLine()
        appendLine("[fec]")
        appendLine("enabled = true")
        appendLine()
        appendLine("[streams]")
        appendLine("tcp = true")
        appendLine("udp = false")
    }
}
