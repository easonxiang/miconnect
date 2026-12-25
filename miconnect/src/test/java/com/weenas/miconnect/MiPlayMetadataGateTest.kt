package com.weenas.miconnect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.json.JSONObject

class MiPlayMetadataGateTest {
    @Test fun cachesLatestMetadataUntilSenderOpensOutput() {
        val gate = MiPlayMetadataGate()
        assertNull(gate.receive(MiPlayMetadata("first", "artist", null)))
        assertNull(gate.receive(MiPlayMetadata("latest", "artist", "album")))
        assertEquals(MiPlayMetadata("latest", "artist", "album"), gate.onOpen())
        assertNull(gate.onOpen())
    }

    @Test fun publishesMetadataImmediatelyAfterOutputIsOpen() {
        val gate = MiPlayMetadataGate()
        assertNull(gate.onOpen())
        val metadata = MiPlayMetadata("title", "artist", "album")
        assertEquals(metadata, gate.receive(metadata))
    }

    @Test fun parsesXiaomiPrefixedMetadataFields() {
        val root = JSONObject("""{"mTitle":"Track","mArtist":"Artist","mAlbum":"Album","mArt":"private-art-url"}""")
        assertEquals(MiPlayMetadata("Track", "Artist", "Album"), MiPlayMetadataParser.parse(root))
    }

    @Test fun parsesStandardMetadataFromNestedObject() {
        val root = JSONObject("""{"media_info":{"title":"Track","artist":"Artist","album":"Album"}}""")
        assertEquals(MiPlayMetadata("Track", "Artist", "Album"), MiPlayMetadataParser.parse(root))
    }

    @Test fun ignoresPayloadWithoutTrackMetadata() {
        assertNull(MiPlayMetadataParser.parse(JSONObject("""{"status":1,"volume":80}""")))
    }

    @Test fun decodesBase64WebpArtworkAndDuration() {
        // Minimal RIFF....WEBP header ("RIFF\0\0\0\0WEBP")
        val webpBase64 = "UklGRgAAAABXRUJQ"
        val root = JSONObject("""{"mTitle":"Song","mArtist":"Singer","mDuration":244813,"mArt":"$webpBase64"}""")
        val parsed = MiPlayMetadataParser.parse(root)!!
        assertEquals("Song", parsed.title)
        assertEquals("Singer", parsed.artist)
        assertEquals(244813L, parsed.durationMs)
        assertEquals(12, parsed.coverArt?.size)
    }
}
