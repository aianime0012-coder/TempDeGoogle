package com.tempdegoogle.app.vpn

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DnsPacketParserTest {

    @Test
    fun `blocklist matches exact and subdomains`() {
        assertTrue(GoogleBlocklist.isBlockedDomain("google-analytics.com"))
        assertTrue(GoogleBlocklist.isBlockedDomain("ssl.google-analytics.com"))
        assertTrue(GoogleBlocklist.isBlockedDomain("region1.app-measurement.com."))
        assertFalse(GoogleBlocklist.isBlockedDomain("grapheneos.org"))
        assertFalse(GoogleBlocklist.isBlockedDomain("example.com"))
    }

    @Test
    fun `parses ipv4 udp dns query and builds nxdomain response`() {
        val queryPacket = buildSampleDnsQueryPacket("app-measurement.com")
        val parsed = DnsPacketParser.parseIpv4UdpDns(queryPacket, queryPacket.size)

        assertNotNull(parsed)
        assertEquals("app-measurement.com", parsed!!.queryDomain)
        assertEquals(0x1234, parsed.transactionId)
        assertEquals(53, parsed.destPort)

        val response = DnsPacketParser.buildNxDomainResponse(parsed)
        // Swapped src and dst IPs
        assertArrayEquals(byteArrayOf(10, 0, 0, 2), response.copyOfRange(12, 16))
        assertArrayEquals(byteArrayOf(10, 0, 0, 1), response.copyOfRange(16, 20))

        // DNS flags at offset 20 (IP) + 8 (UDP) + 2 = 30
        val flagsByte1 = response[30].toInt() and 0xFF
        val flagsByte2 = response[31].toInt() and 0xFF
        assertTrue((flagsByte1 and 0x80) != 0) // QR = 1 (response)
        assertEquals(3, flagsByte2 and 0x0F)   // RCODE = 3 (NXDOMAIN)
    }

    private fun buildSampleDnsQueryPacket(domain: String): ByteArray {
        val qnameBytes = mutableListOf<Byte>()
        for (label in domain.split(".")) {
            qnameBytes.add(label.length.toByte())
            qnameBytes.addAll(label.toByteArray(Charsets.US_ASCII).toList())
        }
        qnameBytes.add(0)

        val dnsPayload = ByteArray(12 + qnameBytes.size + 4)
        dnsPayload[0] = 0x12
        dnsPayload[1] = 0x34
        dnsPayload[2] = 0x01 // RD=1
        dnsPayload[5] = 0x01 // QDCOUNT=1
        qnameBytes.forEachIndexed { idx, b -> dnsPayload[12 + idx] = b }
        val qtypeOffset = 12 + qnameBytes.size
        dnsPayload[qtypeOffset + 1] = 0x01 // A
        dnsPayload[qtypeOffset + 3] = 0x01 // IN

        val totalLen = 20 + 8 + dnsPayload.size
        val pkt = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(pkt).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x45.toByte())
        buf.put(0x00)
        buf.putShort(totalLen.toShort())
        buf.putShort(1)
        buf.putShort(0)
        buf.put(64)
        buf.put(17) // UDP
        buf.putShort(0)
        buf.put(byteArrayOf(10, 0, 0, 1))
        buf.put(byteArrayOf(10, 0, 0, 2))
        buf.putShort(51234.toShort())
        buf.putShort(53)
        buf.putShort((8 + dnsPayload.size).toShort())
        buf.putShort(0)
        buf.put(dnsPayload)
        return pkt
    }
}
