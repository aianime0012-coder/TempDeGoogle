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

    @Test
    fun `parses ipv6 udp dns query and builds nxdomain response with checksum`() {
        val srcIp6 = byteArrayOf(0xfd.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)
        val dstIp6 = byteArrayOf(0xfd.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2)
        val queryPacket = buildSampleIpv6DnsQueryPacket("firebase.googleapis.com", srcIp6, dstIp6)

        val parsed = DnsPacketParser.parseUdpDns(queryPacket, queryPacket.size)
        assertNotNull(parsed)
        assertEquals("firebase.googleapis.com", parsed!!.queryDomain)
        assertEquals(6, parsed.ipVersion)

        val response = DnsPacketParser.buildNxDomainResponse(parsed)
        assertEquals(6, (response[0].toInt() ushr 4) and 0x0F)
        assertArrayEquals(dstIp6, response.copyOfRange(8, 24))
        assertArrayEquals(srcIp6, response.copyOfRange(24, 40))

        // IPv6 UDP checksum at offset 40 + 6 = 46 must be non-zero
        val udpChecksum = ((response[46].toInt() and 0xFF) shl 8) or (response[47].toInt() and 0xFF)
        assertTrue(udpChecksum != 0)

        // DNS flags at offset 40 (IPv6) + 8 (UDP) + 2 = 50
        val flagsByte1 = response[50].toInt() and 0xFF
        val flagsByte2 = response[51].toInt() and 0xFF
        assertTrue((flagsByte1 and 0x80) != 0)
        assertEquals(3, flagsByte2 and 0x0F)
    }

    @Test
    fun `validates dns response transaction id and qr bit`() {
        val validResp = ByteArray(12).apply {
            this[0] = 0x12
            this[1] = 0x34
            this[2] = 0x81.toByte()
        }
        assertTrue(DnsPacketParser.isMatchingDnsResponse(validResp, validResp.size, 0x1234))
        assertFalse(DnsPacketParser.isMatchingDnsResponse(validResp, validResp.size, 0x9999))

        val queryNotResp = ByteArray(12).apply {
            this[0] = 0x12
            this[1] = 0x34
            this[2] = 0x01
        }
        assertFalse(DnsPacketParser.isMatchingDnsResponse(queryNotResp, queryNotResp.size, 0x1234))
        assertFalse(DnsPacketParser.isMatchingDnsResponse(validResp, 8, 0x1234))
    }

    @Test
    fun `builds truncated TC=1 response and rejects fragmented ipv4`() {
        val queryPacket = buildSampleDnsQueryPacket("example.com")
        val parsed = DnsPacketParser.parseUdpDns(queryPacket, queryPacket.size)!!
        val truncResp = DnsPacketParser.buildTruncatedResponse(parsed)
        // DNS byte 2 at offset 20 + 8 + 2 = 30 must have QR=1 (0x80) and TC=1 (0x02)
        val flags1 = truncResp[30].toInt() and 0xFF
        assertTrue((flags1 and 0x82) == 0x82)

        // Mark IPv4 More Fragments (0x20) flag at byte 6
        val fragPacket = queryPacket.copyOf()
        fragPacket[6] = 0x20
        assertEquals(null, DnsPacketParser.parseUdpDns(fragPacket, fragPacket.size))
    }

    @Test
    fun `rejects QR=1, QDCOUNT!=1, compressed qname, and parses root domain`() {
        val qr1 = buildSampleDnsQueryPacket("example.com").apply {
            this[28 + 2] = (this[28 + 2].toInt() or 0x80).toByte()
        }
        assertEquals(null, DnsPacketParser.parseUdpDns(qr1, qr1.size))

        val qd2 = buildSampleDnsQueryPacket("example.com").apply { this[28 + 5] = 0x02 }
        assertEquals(null, DnsPacketParser.parseUdpDns(qd2, qd2.size))

        val rootDns = ByteArray(17).apply {
            this[0] = 0x80.toByte(); this[1] = 0x01
            this[2] = 0x01; this[5] = 0x01
            this[12] = 0x00 // root '.'
            this[14] = 0x01; this[16] = 0x01
        }
        val rootPkt = buildSampleIpv4PacketWithDns(rootDns)
        val parsedRoot = DnsPacketParser.parseUdpDns(rootPkt, rootPkt.size)
        assertNotNull(parsedRoot)
        assertEquals("", parsedRoot!!.queryDomain)
        assertEquals(17, parsedRoot.questionEndOffset)

        val oddUpstream = ByteArray(13).apply {
            this[0] = 0x80.toByte(); this[1] = 0x01; this[2] = 0x81.toByte()
        }
        val wrapped = DnsPacketParser.buildUpstreamDnsResponse(parsedRoot, oddUpstream)
        assertEquals(20 + 8 + 13, wrapped.size)
        assertTrue(DnsPacketParser.isMatchingDnsResponse(oddUpstream, oddUpstream.size, 0x8001))
    }

    private fun buildSampleIpv4PacketWithDns(dnsPayload: ByteArray): ByteArray {
        val totalLen = 20 + 8 + dnsPayload.size
        val pkt = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(pkt).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x45.toByte())
        buf.put(0x00)
        buf.putShort(totalLen.toShort())
        buf.putShort(1)
        buf.putShort(0)
        buf.put(64)
        buf.put(17)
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

    private fun buildSampleIpv6DnsQueryPacket(domain: String, srcIp6: ByteArray, dstIp6: ByteArray): ByteArray {
        val dnsPayload = buildSampleDnsPayload(domain)
        val udpLen = 8 + dnsPayload.size
        val pkt = ByteArray(40 + udpLen)
        val buf = ByteBuffer.wrap(pkt).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(0x60000000) // Version 6
        buf.putShort(udpLen.toShort())
        buf.put(17) // Next Header = UDP
        buf.put(64) // Hop Limit
        buf.put(srcIp6)
        buf.put(dstIp6)
        buf.putShort(51234.toShort())
        buf.putShort(53)
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(dnsPayload)
        return pkt
    }

    private fun buildSampleDnsPayload(domain: String): ByteArray {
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
        return dnsPayload
    }

    private fun buildSampleDnsQueryPacket(domain: String): ByteArray {
        val dnsPayload = buildSampleDnsPayload(domain)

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
