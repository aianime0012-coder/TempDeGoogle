package com.tempdegoogle.app.vpn

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedDnsUdpPacket(
    val ipVersion: Int,
    val ipHeaderLength: Int,
    val sourceIp: ByteArray,
    val destIp: ByteArray,
    val sourcePort: Int,
    val destPort: Int,
    val dnsPayload: ByteArray,
    val questionEndOffset: Int,
    val transactionId: Int,
    val queryDomain: String
)

/**
 * Pure-Kotlin IPv4 + IPv6 + UDP + DNS packet parser and response builder for the local VPN DNS sinkhole.
 */
object DnsPacketParser {

    fun isMatchingDnsResponse(response: ByteArray, length: Int, expectedTransactionId: Int): Boolean {
        if (length < 12 || length > response.size) return false
        val txId = ((response[0].toInt() and 0xFF) shl 8) or (response[1].toInt() and 0xFF)
        val isResponse = (response[2].toInt() and 0x80) != 0
        return txId == expectedTransactionId && isResponse
    }

    fun parseUdpDns(packet: ByteArray, length: Int): ParsedDnsUdpPacket? {
        if (length < 1 || length > packet.size) return null
        return when ((packet[0].toInt() ushr 4) and 0x0F) {
            4 -> parseIpv4UdpDns(packet, length)
            6 -> parseIpv6UdpDns(packet, length)
            else -> null
        }
    }

    fun parseIpv4UdpDns(packet: ByteArray, length: Int): ParsedDnsUdpPacket? {
        if (length < 28 || length > packet.size) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
        if (ipHeaderLen < 20 || length < ipHeaderLen + 8 + 12) return null

        val totalLen = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        if (totalLen < ipHeaderLen + 8 + 12 || totalLen > length) return null

        // Reject fragmented IPv4 packets (MF flag or non-zero fragment offset)
        val fragFlagsAndOffset = ((packet[6].toInt() and 0x3F) shl 8) or (packet[7].toInt() and 0xFF)
        if (fragFlagsAndOffset != 0) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // UDP only

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        return parseUdpPayload(4, ipHeaderLen, srcIp, dstIp, packet, totalLen)
    }

    fun parseIpv6UdpDns(packet: ByteArray, length: Int): ParsedDnsUdpPacket? {
        if (length < 40 + 8 + 12 || length > packet.size) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 6) return null

        val payloadLen = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        if (payloadLen < 8 + 12 || 40 + payloadLen > length) return null

        val nextHeader = packet[6].toInt() and 0xFF
        if (nextHeader != 17) return null // UDP only (no extension headers)

        val srcIp = packet.copyOfRange(8, 24)
        val dstIp = packet.copyOfRange(24, 40)
        return parseUdpPayload(6, 40, srcIp, dstIp, packet, 40 + payloadLen)
    }

    private fun parseUdpPayload(
        ipVersion: Int,
        ipHeaderLen: Int,
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        length: Int
    ): ParsedDnsUdpPacket? {
        val buf = ByteBuffer.wrap(packet, ipHeaderLen, length - ipHeaderLen).order(ByteOrder.BIG_ENDIAN)
        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF
        val udpLen = buf.short.toInt() and 0xFFFF
        buf.short // checksum

        if (dstPort != 53 || udpLen < 8 + 12 || ipHeaderLen + udpLen > length) return null

        val dnsPayload = packet.copyOfRange(ipHeaderLen + 8, ipHeaderLen + udpLen)
        // Must be a standard query (QR=0) with QDCOUNT == 1
        if ((dnsPayload[2].toInt() and 0x80) != 0) return null
        val qdCount = ((dnsPayload[4].toInt() and 0xFF) shl 8) or (dnsPayload[5].toInt() and 0xFF)
        if (qdCount != 1) return null

        val txId = ((dnsPayload[0].toInt() and 0xFF) shl 8) or (dnsPayload[1].toInt() and 0xFF)
        val qnameResult = parseQName(dnsPayload, 12) ?: return null
        val questionEndOffset = qnameResult.second + 4
        if (questionEndOffset > dnsPayload.size) return null

        return ParsedDnsUdpPacket(
            ipVersion = ipVersion,
            ipHeaderLength = ipHeaderLen,
            sourceIp = srcIp,
            destIp = dstIp,
            sourcePort = srcPort,
            destPort = dstPort,
            dnsPayload = dnsPayload,
            questionEndOffset = questionEndOffset,
            transactionId = txId,
            queryDomain = qnameResult.first
        )
    }

    fun buildNxDomainResponse(query: ParsedDnsUdpPacket): ByteArray {
        val truncatedLen = query.questionEndOffset.coerceAtLeast(12).coerceAtMost(query.dnsPayload.size)
        val dnsResp = query.dnsPayload.copyOf(truncatedLen)
        if (dnsResp.size >= 12) {
            // QR=1, keep Opcode & RD
            dnsResp[2] = ((dnsResp[2].toInt() and 0x79) or 0x80).toByte()
            // RA=1, Z=0, AD=0, keep CD (0x10), RCODE=3 (NXDOMAIN)
            dnsResp[3] = ((dnsResp[3].toInt() and 0x10) or 0x83).toByte()
            // QDCOUNT = 1, zero out ANCOUNT, NSCOUNT, ARCOUNT
            dnsResp[4] = 0
            dnsResp[5] = 1
            for (i in 6 until 12) dnsResp[i] = 0
        }
        return wrapUdpResponse(query, dnsResp)
    }

    fun buildTruncatedResponse(query: ParsedDnsUdpPacket): ByteArray {
        val truncatedLen = query.questionEndOffset.coerceAtLeast(12).coerceAtMost(query.dnsPayload.size)
        val dnsResp = query.dnsPayload.copyOf(truncatedLen)
        if (dnsResp.size >= 12) {
            // QR=1, TC=1 (0x02) so client retries over TCP or handles truncation cleanly
            dnsResp[2] = ((dnsResp[2].toInt() and 0x79) or 0x82).toByte()
            dnsResp[3] = ((dnsResp[3].toInt() and 0x10) or 0x80).toByte()
            dnsResp[4] = 0
            dnsResp[5] = 1
            for (i in 6 until 12) dnsResp[i] = 0
        }
        return wrapUdpResponse(query, dnsResp)
    }

    fun buildUpstreamDnsResponse(query: ParsedDnsUdpPacket, upstreamDnsPayload: ByteArray): ByteArray {
        return wrapUdpResponse(query, upstreamDnsPayload)
    }

    private fun wrapUdpResponse(query: ParsedDnsUdpPacket, dnsPayload: ByteArray): ByteArray {
        return if (query.ipVersion == 6) {
            wrapIpv6Udp(
                srcIp = query.destIp,
                dstIp = query.sourceIp,
                srcPort = query.destPort,
                dstPort = query.sourcePort,
                payload = dnsPayload
            )
        } else {
            wrapIpv4Udp(
                srcIp = query.destIp,
                dstIp = query.sourceIp,
                srcPort = query.destPort,
                dstPort = query.sourcePort,
                payload = dnsPayload
            )
        }
    }

    private fun parseQName(dns: ByteArray, startOffset: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var idx = startOffset
        var terminated = false
        while (idx < dns.size) {
            val len = dns[idx].toInt() and 0xFF
            idx++
            if (len == 0) {
                terminated = true
                break
            }
            if ((len and 0xC0) != 0) return null // Reject compressed/reserved label types
            if (idx + len > dns.size) return null
            labels.add(String(dns, idx, len, Charsets.US_ASCII))
            idx += len
        }
        if (!terminated) return null
        return labels.joinToString(".") to idx
    }

    private fun wrapIpv4Udp(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpLen = 8 + payload.size
        val totalLen = ipHeaderLen + udpLen
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)

        buf.put(0x45.toByte())
        buf.put(0x00)
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort())
        buf.put(64)
        buf.put(17)
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)

        val ipChecksum = ipv4Checksum(packet, ipHeaderLen)
        packet[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        packet[11] = (ipChecksum and 0xFF).toByte()

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(payload)

        val udpChecksum = ipv4UdpChecksum(srcIp, dstIp, packet, ipHeaderLen, udpLen)
        packet[ipHeaderLen + 6] = ((udpChecksum ushr 8) and 0xFF).toByte()
        packet[ipHeaderLen + 7] = (udpChecksum and 0xFF).toByte()

        return packet
    }

    private fun wrapIpv6Udp(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 40
        val udpLen = 8 + payload.size
        val totalLen = ipHeaderLen + udpLen
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)

        buf.putInt(0x60000000)
        buf.putShort(udpLen.toShort())
        buf.put(17) // Next Header: UDP
        buf.put(64) // Hop Limit
        buf.put(srcIp)
        buf.put(dstIp)

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(payload)

        val udpChecksum = ipv6UdpChecksum(srcIp, dstIp, packet, ipHeaderLen, udpLen)
        packet[ipHeaderLen + 6] = ((udpChecksum ushr 8) and 0xFF).toByte()
        packet[ipHeaderLen + 7] = (udpChecksum and 0xFF).toByte()

        return packet
    }

    private fun ipv4Checksum(buf: ByteArray, length: Int): Int {
        var sum = 0
        var i = 0
        while (i < length) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            if ((sum and 0xFFFF0000.toInt()) != 0) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            i += 2
        }
        return sum.inv() and 0xFFFF
    }

    private fun ipv4UdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        var sum = 0
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += 17
        sum += udpLen

        var i = 0
        while (i + 1 < udpLen) {
            val word = ((packet[udpOffset + i].toInt() and 0xFF) shl 8) or
                (packet[udpOffset + i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < udpLen) {
            sum += (packet[udpOffset + i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val result = sum.inv() and 0xFFFF
        return if (result == 0) 0xFFFF else result
    }

    private fun ipv6UdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        var sum = 0
        for (i in 0 until 16 step 2) {
            sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
            sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
        }
        sum += udpLen
        sum += 17 // Next Header: UDP

        var i = 0
        while (i + 1 < udpLen) {
            val word = ((packet[udpOffset + i].toInt() and 0xFF) shl 8) or
                (packet[udpOffset + i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < udpLen) {
            sum += (packet[udpOffset + i].toInt() and 0xFF) shl 8
        }

        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val result = sum.inv() and 0xFFFF
        return if (result == 0) 0xFFFF else result
    }
}
