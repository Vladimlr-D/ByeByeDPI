package io.github.romanvht.byedpi.lab

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

internal object DnsWire {
    const val maxMessageSize = 4096
    fun question(host: String, type: Int, id: Int): ByteArray {
        require(type == 1 || type == 28)
        require(dnsBenchmarkDomain(host) == host)
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { writer ->
            writer.writeShort(id)
            writer.writeShort(0x0100)
            writer.writeShort(1)
            repeat(3) { writer.writeShort(0) }
            for (label in host.split('.')) {
                writer.writeByte(label.length)
                writer.writeBytes(label)
            }
            writer.writeByte(0)
            writer.writeShort(type)
            writer.writeShort(1)
        }
        return output.toByteArray()
    }

    /** Returns the RCODE and whether the answer section includes an address of the requested type. */
    fun answer(bytes: ByteArray, query: ByteArray, type: Int): Pair<Int, Boolean> {
        require(bytes.size in query.size..maxMessageSize)
        fun number(offset: Int): Int = (bytes[offset].toInt() and 255) * 256 + (bytes[offset + 1].toInt() and 255)
        require(bytes[0] == query[0] && bytes[1] == query[1])
        val flags = number(2)
        require(flags and 0x8000 != 0 && flags and 0x0200 == 0 && number(4) == 1)
        require(bytes.copyOfRange(12, query.size).contentEquals(query.copyOfRange(12, query.size)))
        val rcode = flags and 15
        if (rcode != 0) return rcode to false
        var position = query.size
        var address = false
        repeat(number(6)) {
            while (true) {
                val label = bytes[position++].toInt() and 255
                if (label == 0) break
                if (label and 0xC0 == 0xC0) {
                    require(((label and 0x3F) * 256 + (bytes[position++].toInt() and 255)) < bytes.size)
                    break
                }
                require(label in 1..63)
                position += label
                require(position < bytes.size)
            }
            val recordType = number(position)
            val recordClass = number(position + 2)
            val length = number(position + 8)
            position += 10 + length
            require(position <= bytes.size)
            if (recordClass == 1 && recordType == type && length == if (type == 1) 4 else 16) address = true
        }
        return 0 to address
    }
}
