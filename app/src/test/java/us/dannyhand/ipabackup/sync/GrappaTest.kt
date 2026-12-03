package us.dannyhand.ipabackup.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import us.dannyhand.ipabackup.plist.BinaryPlist

class GrappaTest {
    /** rustunes' published vectors (MIT): request, reply, decoded reply, derived key, an operation file and its signature. */
    @Test fun matchesThePublishedVectors() {
        val bytes = javaClass.getResource("/sync/grappa-fixed-vectors.plist")!!.readBytes()
        val vectors = BinaryPlist.parse(bytes) as List<*>
        assertEquals(4, vectors.size)
        for (v in vectors) {
            val m = v as Map<*, *>
            fun field(name: String) = m[name] as ByteArray
            assertArrayEquals(field("request"), Grappa.HOST_REQUEST)
            assertArrayEquals(field("decoded"), Grappa.decode(field("reply")))
            val signer = Grappa.Signer(field("reply"))
            assertArrayEquals(field("key"), signer.key)
            assertArrayEquals(field("sidecar"), signer.sign(field("operation")))
        }
    }

    @Test fun refusesOtherReplyShapes() {
        assertThrows(Exception::class.java) { Grappa.Signer(ByteArray(82) { 1 }) }
        assertThrows(Exception::class.java) { Grappa.Signer(ByteArray(83) { 1 }) }
        Grappa.Signer(ByteArray(83) { if (it == 18) 0x40 else 1 })
    }
}
