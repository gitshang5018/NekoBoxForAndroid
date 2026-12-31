package io.nekohasekai.sagernet.bg

import org.junit.Assert.assertEquals
import org.junit.Test

// 输出尾巴：进程没起来时拼进报错的那几行。只留最后若干行、单行截断、
// 取出时才脱敏（原文只在内存里）。
class OutputTailTest {

    @Test
    fun keepsOnlyLastLines() {
        val tail = OutputTail(maxLines = 3)
        repeat(5) { tail.add("line $it") }
        assertEquals("line 2\nline 3\nline 4", tail.text { it })
    }

    @Test
    fun truncatesLongLines() {
        val tail = OutputTail()
        tail.add("x".repeat(1000))
        assertEquals(500, tail.text { it }.length)
    }

    @Test
    fun redactsOnRead() {
        val tail = OutputTail()
        tail.add("password=hunter2")
        assertEquals("password=***", tail.text { it.replace("hunter2", "***") })
    }

    @Test
    fun emptyWhenNoOutput() {
        assertEquals("", OutputTail().text { it })
    }
}
