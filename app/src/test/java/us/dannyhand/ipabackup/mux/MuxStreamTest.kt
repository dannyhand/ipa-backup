package us.dannyhand.ipabackup.mux

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MuxStreamTest {
    private val seg = "st_size\u000075958\u0000".toByteArray()

    @Test fun inOrderSegmentIsKept() = assertArrayEquals(seg, MuxStream.freshPart(1000, 1000, seg))

    // The failure seen on the device: a segment sent again. Passing it on shifted every later reply.
    @Test fun repeatedSegmentIsDropped() = assertArrayEquals(ByteArray(0), MuxStream.freshPart(1000 + seg.size, 1000, seg))

    @Test fun overlappingSegmentKeepsOnlyTheNewTail() =
        assertArrayEquals(seg.copyOfRange(4, seg.size), MuxStream.freshPart(1004, 1000, seg))

    @Test fun segmentAfterAGapIsNotPassedOn() = assertNull(MuxStream.freshPart(1000, 1100, seg))

    @Test fun sequenceNumbersWrap() {
        val expected = Int.MAX_VALUE + 5 // wrapped past 2^31
        assertArrayEquals(seg, MuxStream.freshPart(expected, expected, seg))
        assertArrayEquals(seg.copyOfRange(3, seg.size), MuxStream.freshPart(Int.MIN_VALUE + 1, Int.MAX_VALUE - 1, seg))
    }
}
