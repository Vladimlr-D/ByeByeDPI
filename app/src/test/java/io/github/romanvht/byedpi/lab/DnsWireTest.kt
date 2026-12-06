package io.github.romanvht.byedpi.lab

import org.junit.Assert.*
import org.junit.Test

class DnsWireTest {
    @Test fun recognizesAddressAndRejectsMismatchedQuestion() {
        val query = DnsWire.question("example.org", 1, 352)
        val response = query.copyOf().apply {
            this[2] = 0x81.toByte()
            this[3] = 0x80.toByte()
            this[7] = 1
        } + byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 8, 0, 4, 1, 2, 3, 4)
        assertEquals(0 to true, DnsWire.answer(response, query, 1))
        assertThrows(IllegalArgumentException::class.java) {
            DnsWire.answer(response, DnsWire.question("example.com", 1, 352), 1)
        }
    }
}
