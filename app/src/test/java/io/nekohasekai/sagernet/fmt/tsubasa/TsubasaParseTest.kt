package io.nekohasekai.sagernet.fmt.tsubasa

import io.nekohasekai.sagernet.fmt.ExternalDialTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// 样本全是假密钥。链接格式照上游 subscribe.ParseURI（v314.03）。
class TsubasaParseTest {

    @Test
    fun `基本链接`() {
        val bean = parseTsubasa("tsubasa://fake-password@192.0.2.1:15300?obfs=tls#Main")
        assertEquals("Main", bean.name)
        assertEquals("192.0.2.1", bean.serverAddress)
        assertEquals(15300, bean.serverPort)
        assertEquals("fake-password", bean.password)
        assertEquals("udp", bean.transport)
        assertEquals("tls", bean.obfs)
    }

    @Test
    fun `全字段链接与导出往返`() {
        val link = "tsubasa://fake-password@tsubasa.example.com:15300" +
            "?transport=faketcp-auto&look=quic&sni=www.example.org&hello=browser" +
            "&via=fake-via&ip=10.9.0.5%2F24#node-1"
        val bean = parseTsubasa(link)
        assertEquals("faketcp-auto", bean.transport)
        assertEquals("quic", bean.look)
        assertEquals("www.example.org", bean.sni)
        assertEquals("browser", bean.hello)
        assertEquals("fake-via", bean.via)
        assertEquals("10.9.0.5/24", bean.ip)
        val again = parseTsubasa(bean.toUri())
        assertEquals(bean.transport, again.transport)
        assertEquals(bean.look, again.look)
        assertEquals(bean.sni, again.sni)
        assertEquals(bean.via, again.via)
        assertEquals(bean.ip, again.ip)
        assertEquals(bean.password, again.password)
    }

    @Test
    fun `旧 tcp transport 按 udp`() {
        val bean = parseTsubasa("tsubasa://fake@192.0.2.1:15300?transport=tcp&look=tls")
        assertEquals("udp", bean.transport)
        assertEquals("quic", bean.look)
    }

    @Test
    fun `坏链接被拒`() {
        assertThrows(Exception::class.java) {
            parseTsubasa("tsubasa://fake@192.0.2.1:15300?transport=bogus")
        }
        assertThrows(Exception::class.java) {
            parseTsubasa("tsubasa://fake@192.0.2.1:15300?obfs=bogus")
        }
        // look 与 obfs 不能同时有
        assertThrows(Exception::class.java) {
            parseTsubasa("tsubasa://fake@192.0.2.1:15300?look=quic&obfs=tls")
        }
        // look=tls 只配 faketcp
        assertThrows(Exception::class.java) {
            parseTsubasa("tsubasa://fake@192.0.2.1:15300?look=tls")
        }
    }

    @Test
    fun `映射配置拨本机且去掉 also ports`() {
        val bean = parseTsubasa(
            "tsubasa://fake-password@192.0.2.1:15300?obfs=tls&also=192.0.2.2&ports=443,8443#Main"
        )
        val config = bean.buildTsubasaConfig(10808, ExternalDialTarget.Mapped(23456))
        assertTrue(config.contains("127.0.0.1:23456"))
        assertTrue(config.contains("socks-listen = \"127.0.0.1:10808\""))
        assertFalse(config.contains("also="))
        assertFalse(config.contains("ports="))
        assertFalse(config.contains("192.0.2.1"))
    }

    @Test
    fun `faketcp 配置生成明确报错`() {
        val bean = parseTsubasa("tsubasa://fake@192.0.2.1:15300?transport=faketcp")
        assertThrows(IllegalArgumentException::class.java) {
            bean.buildTsubasaConfig(10808, ExternalDialTarget.Mapped(23456))
        }
    }
}
