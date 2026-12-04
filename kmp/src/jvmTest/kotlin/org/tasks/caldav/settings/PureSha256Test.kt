package org.tasks.caldav.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Vectors generated 2026-12-04 with macOS shasum -a 256 (oracle cross-check, same as CI lint). */
class PureSha256Test {

    @Test fun emptyInput() =
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            PureSha256.hashHex(ByteArray(0)),
        )

    @Test fun abc() =
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            PureSha256.hashHex("abc".encodeToByteArray()),
        )

    @Test fun quickBrownFox() =
        assertEquals(
            "d7a8fbb307d7809469ca9abcb0082e4f8d5651e46d3cdb762d02d0bf37c9e592",
            PureSha256.hashHex("The quick brown fox jumps over the lazy dog".encodeToByteArray()),
        )

    @Test fun fiftySixBytesPaddingBoundary() =
        assertEquals(
            "b35439a4ac6f0948b6d6f9e3c6af0f5f590ce20f1bde7090ef7970686ec6738a",
            PureSha256.hashHex("a".repeat(56).encodeToByteArray()),
        )

    @Test fun sixtyFourBytesWholeBlock() =
        assertEquals(
            "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
            PureSha256.hashHex("a".repeat(64).encodeToByteArray()),
        )

    @Test fun multiBlock() =
        assertEquals(
            "c57e9278af78fa3cab38667bef4ce29d783787a2f731d4e12200270f0c32320a",
            PureSha256.hashHex("a".repeat(127).encodeToByteArray()),
        )

    @Test fun unicodePayload() =
        assertEquals(
            "a7e46d54289812af2aa5b08c2fbab5d24bccfc6586df55b187272c8a2a31c85f",
            PureSha256.hashHex("caf\u00e9 \u2615".encodeToByteArray()),
        )
}
