package com.weenas.miconnect.wfd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MiPlayWfdSessionTest {

    @Test
    fun negotiatesV2AudioCodecsDynamicCseqMultiPortAndTeardown() {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val ready = CountDownLatch(1)
        val ended = CountDownLatch(1)
        var endedReason: String? = null
        val acceptedPorts = mutableListOf<Int>()
        var setupMultiPortHeader: String? = null

        val phoneThread = Thread {
            val s1 = server.accept().apply { soTimeout = 5000 }
            val s2 = server.accept().apply { soTimeout = 5000 }
            val s3 = server.accept().apply { soTimeout = 5000 }
            acceptedPorts += listOf(s1.port, s2.port, s3.port)

            val input = BufferedInputStream(s1.getInputStream())
            val output = BufferedOutputStream(s1.getOutputStream())

            fun write(msg: String) {
                output.write(msg.toByteArray(Charsets.US_ASCII))
                output.flush()
            }

            fun readMsg(): Pair<String, String> {
                val head = ByteArrayOutputStream()
                var matched = 0
                while (matched < 4) {
                    val b = input.read()
                    if (b < 0) error("EOF")
                    head.write(b)
                    matched = when {
                        matched == 0 && b == '\r'.code -> 1
                        matched == 1 && b == '\n'.code -> 2
                        matched == 2 && b == '\r'.code -> 3
                        matched == 3 && b == '\n'.code -> 4
                        b == '\r'.code -> 1
                        else -> 0
                    }
                }
                val h = head.toString("US-ASCII")
                val len = Regex("Content-Length:\\s*(\\d+)", RegexOption.IGNORE_CASE)
                    .find(h)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val body = if (len > 0) {
                    val buf = ByteArray(len)
                    var off = 0
                    while (off < len) off += input.read(buf, off, len - off)
                    String(buf, Charsets.US_ASCII)
                } else ""
                return h to body
            }

            write("OPTIONS * RTSP/1.0\r\nCSeq: 2\r\nRequire: org.wfa.wfd1.0\r\n\r\n")
            val optResp = readMsg().first
            assertTrue(optResp.startsWith("RTSP/1.0 200 OK") && optResp.contains("CSeq: 2"))

            val rcvOpt = readMsg().first
            assertTrue(rcvOpt.startsWith("OPTIONS * RTSP/1.0"))
            write("RTSP/1.0 200 OK\r\nCSeq: 1\r\n\r\n")

            val getBody = "wfd_audio_codecs_v2\r\nwfd_video_formats\r\nwfd_client_rtp_ports\r\n"
            write("GET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 3\r\nContent-Length: ${getBody.length}\r\n\r\n$getBody")
            val getResp = readMsg()
            assertTrue(getResp.first.contains("CSeq: 3"))
            assertTrue(getResp.second.contains("wfd_audio_codecs_v2: 15 3 3"))

            val setBody = "wfd_audio_codecs_v2: 1 1\r\nwfd_client_rtp_ports: RTP/AVP/TCP;interleaved mode=play\r\n"
            write("SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 4\r\nContent-Length: ${setBody.length}\r\n\r\n$setBody")
            assertTrue(readMsg().first.contains("CSeq: 4"))

            val trigBody = "wfd_trigger_method: SETUP\r\n"
            write("SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 5\r\nContent-Length: ${trigBody.length}\r\n\r\n$trigBody")
            assertTrue(readMsg().first.contains("CSeq: 5"))

            val setupReq = readMsg().first
            assertTrue(setupReq.startsWith("SETUP "))
            setupMultiPortHeader = setupReq.lines().firstOrNull { it.startsWith("MultiPort:", ignoreCase = true) }
            write("RTSP/1.0 200 OK\r\nCSeq: 2\r\nSession: 1957747793;timeout=20\r\n\r\n")

            val playReq = readMsg().first
            assertTrue(playReq.startsWith("PLAY "))
            write("RTSP/1.0 200 OK\r\nCSeq: 3\r\nSession: 1957747793;timeout=20\r\n\r\n")
            write("TIME_OFFSET rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 6\r\nTimeOffset:1000\r\n\r\n")
            assertTrue(readMsg().first.contains("CSeq: 6"))

            assertTrue(ready.await(5, TimeUnit.SECONDS))
            val tdBody = "wfd_trigger_method: TEARDOWN\r\n"
            write("SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 7\r\nContent-Length: ${tdBody.length}\r\n\r\n$tdBody")
            assertTrue(readMsg().first.contains("CSeq: 7"))

            listOf(s1, s2, s3).forEach { runCatching { it.close() } }
            server.close()
        }.apply { isDaemon = true; start() }

        val session = MiPlayWfdSession(
            peer = InetAddress.getByName("127.0.0.1"),
            peerPort = server.localPort,
            onReady = { ready.countDown() },
            onFirstAudio = {},
            onActivity = {},
            onPcm = { _, _ -> },
            onEnded = { reason ->
                endedReason = reason
                ended.countDown()
            }
        )
        session.start()

        assertTrue("RTSP handshake did not reach ready", ready.await(5, TimeUnit.SECONDS))
        assertTrue("TEARDOWN did not end session", ended.await(5, TimeUnit.SECONDS))
        assertEquals("phone sent WFD TEARDOWN", endedReason)
        assertEquals(3, acceptedPorts.size)
        assertEquals("MultiPort: image_port=${acceptedPorts[1]};multi_port=${acceptedPorts[2]}", setupMultiPortHeader?.trim())
        phoneThread.join(2000)
    }
}
