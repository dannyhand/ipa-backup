package us.dannyhand.ipabackup.sync

import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Signing the operation files of a Music sync ("Grappa").
 *
 * In a com.apple.atc session the host sends a Grappa request (in RequestingSync), the device answers with
 * an 83-byte reply (in ReadyForSync), and every operation file the host stages must come with a 21-byte
 * signature, "<name>.cig", made from that reply and the file's exact bytes. The device then imports the
 * operations itself, so the library entries it writes (the per-song "integrity" value included) are its own.
 *
 * Apple's signer isn't public. This is the calculation for one fixed host request, as published and verified
 * by the rustunes project (MIT, © 2026 Feim Biba, https://github.com/fbiba/rustunes, docs/02 section 11.4),
 * reduced to standard AES, HMAC and SHA-1:
 *  1. D = AES-128-CBC decryption of reply[19..83), IV reply[2..18), key sixteen 0x95 bytes.
 *  2. K = AES-128 encryption, under a fixed key, of D[1..17) ^ D[39..55) ^ KEY_XOR.
 *  3. signature = 01 followed by HMAC-SHA1(K, file) ^ D[18..38) ^ TAG_XOR.
 */
object Grappa {
    /** The host request the calculation belongs to; sent as HostInfo.Grappa. */
    val HOST_REQUEST: ByteArray = hex(
        "0101111111111111111111111111111111110440bc2785e0dbf166361e07980a" +
            "5ea48dba95b3b8ea265d62aefea51bb7b190e0b77126290ad39bb13fecc08c25" +
            "a9561c517ac11e64905da029e61bdfd0ba22c313"
    )
    private val WRAP_KEY = hex("7776eb98ab6ce602e8e892e41ba7e915")
    private val KEY_XOR = hex("c6c7c4c5cacbc8c9cecfcccdb2b3b0b1")
    private val TAG_XOR = hex("f9fafbfcfdfefff0f1f2f3f4f5f6f7e8e9eaebec")

    /** Signs operation files for one session, from the device's ReadyForSync Grappa reply. */
    class Signer(reply: ByteArray) {
        internal val key: ByteArray
        private val tagMask: ByteArray

        init {
            // Only the reply shape seen for HOST_REQUEST: 83 bytes starting 01 01, byte 18 = 0x40.
            if (reply.size != 83 || reply[0] != 1.toByte() || reply[1] != 1.toByte() || reply[18] != 0x40.toByte())
                throw IOException("The device's sync authorisation reply has a shape this app can't sign for (${reply.size} bytes)")
            val d = decode(reply)
            val k = ByteArray(16) { (d[1 + it].toInt() xor d[39 + it].toInt() xor KEY_XOR[it].toInt()).toByte() }
            key = Cipher.getInstance("AES/ECB/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(WRAP_KEY, "AES"))
                doFinal(k)
            }
            tagMask = ByteArray(20) { (d[18 + it].toInt() xor TAG_XOR[it].toInt()).toByte() }
        }

        /** The contents of "<name>.cig" for an operation file, which must be staged byte for byte as signed. */
        fun sign(operationFile: ByteArray): ByteArray {
            val tag = Mac.getInstance("HmacSHA1").run {
                init(SecretKeySpec(key, "HmacSHA1"))
                doFinal(operationFile)
            }
            return ByteArray(21) { if (it == 0) 1 else (tag[it - 1].toInt() xor tagMask[it - 1].toInt()).toByte() }
        }
    }

    /** AES-128-CBC decryption of reply[19..83) with IV reply[2..18). */
    internal fun decode(reply: ByteArray): ByteArray = Cipher.getInstance("AES/CBC/NoPadding").run {
        init(Cipher.DECRYPT_MODE, SecretKeySpec(ByteArray(16) { 0x95.toByte() }, "AES"), IvParameterSpec(reply.copyOfRange(2, 18)))
        doFinal(reply, 19, 64)
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
