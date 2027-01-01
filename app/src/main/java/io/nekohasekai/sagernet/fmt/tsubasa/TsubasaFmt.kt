package io.nekohasekai.sagernet.fmt.tsubasa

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

// fork 内核原生 tsubasa outbound（with_tsubasa）：不再起 yamabiko sidecar。
// Android 无 CAP_NET_RAW，faketcp-auto 由内核降级 udp 并打 Warn；显式
// faketcp 内核直接报错说明原因。via/also/ports/hello 原生全支持。
fun buildSingBoxOutboundTsubasaBean(bean: TsubasaBean): moe.matsuri.nb4a.SingBoxOptions.Outbound_TsubasaOptions {
    return moe.matsuri.nb4a.SingBoxOptions.Outbound_TsubasaOptions().apply {
        type = "tsubasa"
        server = bean.serverAddress
        server_port = bean.serverPort
        password = bean.password
        if (bean.transport.isNotEmpty()) transport = bean.transport
        if (bean.obfs.isNotEmpty()) obfs = bean.obfs
        if (bean.look.isNotEmpty()) {
            look = bean.look
            if (bean.sni.isNotEmpty()) sni = bean.sni
        }
        if (bean.hello.isNotEmpty()) hello = bean.hello
        if (bean.ip.isNotEmpty()) ip = bean.ip
        if (bean.also.isNotEmpty()) {
            also = bean.also.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (bean.ports.isNotEmpty()) {
            ports = bean.ports.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .map { it.toIntOrNull() ?: error("tsubasa: bad ports") }
        }
        if (bean.via.isNotEmpty()) via = bean.via
    }
}
