package us.dannyhand.ipabackup.sync

import us.dannyhand.ipabackup.plist.BinaryPlistWriter
import us.dannyhand.ipabackup.plist.Plist
import us.dannyhand.ipabackup.service.ByteConnection
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Client for com.apple.atc ("AirTraffic"), the sync service of iOS 5 and later that iTunes uses to change the
 * Music library. The device does the import itself, so it writes every database entry (and each song's
 * integrity value) the way it does for iTunes.
 *
 * Messages are binary plists, each after its length as a little-endian u32 (unlike other lockdown services):
 * a dictionary with Command, Session and optional Params. A sync:
 *
 *     host                                   device
 *      Ping ->                               <- Pong, Capabilities, InstalledAssets, AssetMetrics, SyncAllowed
 *      RequestingSync (anchors, HostInfo     <- SyncAllowed, ReadyForSync (anchors, Grappa reply)
 *        with the Grappa request) ->
 *      (stage the signed operation file over AFC)
 *      FinishedSyncingMetadata ->            <- Progress…, AssetManifest (files it wants) or SyncFinished
 *      (upload each over AFC)
 *      FileComplete / FileError per asset -> <- SyncFinished
 *
 * After the rustunes project's description of the protocol (MIT, © 2026 Feim Biba, docs/02), and betterTunes'
 * notes on iOS 6 (tested there on 6.1.3).
 */
class Atc(private val conn: ByteConnection, private val trace: (String) -> Unit = {}) {
    private var session = 1L

    /** A file the device asks for: the track's persistent ID (signed decimal), its type, and which parts. */
    data class Asset(val id: String, val type: String, val parts: Long) {
        val wantsAudio get() = parts and 1L != 0L
        val wantsArtwork get() = parts and 2L != 0L
    }

    sealed class Event {
        data class Manifest(val assets: List<Asset>) : Event()
        data class Progress(val fraction: Double) : Event()
        object Finished : Event()
        data class Failed(val code: Long) : Event()
    }

    class Ready(val anchor: String, val grappa: ByteArray)

    /** Greets the device and waits until it allows a sync. Returns the asset types it takes from no computer. */
    fun handshake(): List<String> {
        send("Ping", null)
        var grappa = false
        while (true) {
            val (command, params) = read(60_000)
            when (command) {
                "Capabilities" -> grappa = params.containsKey("GrappaSupportInfo")
                "SyncAllowed" -> {
                    if (params["DataProtected"] == true) throw IOException("Unlock the device once, then try again.")
                    // iTunes manages this device's music itself ("Manually manage music" off). betterTunes saw an iPod
                    // touch on iOS 8.4.1 erase all its music after a sync from outside iTunes in that state.
                    if (params["ManualSync"] == false) throw IOException(
                        "iTunes manages this device's music by itself (\"Manually manage music\" is off). " +
                            "Adding songs from here could make it erase its music, so it isn't done.")
                    val disabled = (params["DisabledAssetTypes"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                    if ("Music" in disabled) throw IOException("The device takes no music from computers.")
                    if (!grappa) throw IOException("The device didn't offer the sync authorisation (Grappa) this needs.")
                    return disabled
                }
                "SyncFailed" -> throw failed(params)
            }
        }
    }

    /** Asks to sync Media at the device's current [anchor], as the library [libraryId]. */
    fun requestSync(libraryId: String, hostName: String, anchor: String): Ready {
        session++
        val hostInfo = linkedMapOf<String, Any>(
            "Type" to "iTunes",
            // A compatibility profile: devices want at least 10.5.0.115.
            "Version" to "12.8.3.1",
            "MacOSVersion" to "10.13.6",
            "SyncHostName" to hostName,
            "LibraryID" to libraryId,
            "SyncedDataclasses" to listOf("Media"),
            "SyncedAssetTypes" to listOf("Music"),
            "Wakeable" to 0L,
            "Grappa" to Grappa.HOST_REQUEST,
        )
        send("RequestingSync", linkedMapOf(
            "Dataclasses" to listOf("Media", "Book", "Keybag"),
            "DataclassAnchors" to anchors(anchor),
            "HostInfo" to hostInfo,
        ))
        while (true) {
            val (command, params) = read(120_000)
            when (command) {
                "ReadyForSync" -> {
                    val media = (params["DataclassAnchors"] as? Map<*, *>)?.get("Media")
                        ?: throw IOException("ReadyForSync without a Media anchor")
                    val reply = ((params["DeviceInfo"] as? Map<*, *>)?.get("Grappa") as? ByteArray)
                        ?: throw IOException("ReadyForSync without the authorisation reply")
                    return Ready(media.toString(), reply)
                }
                "SyncFailed" -> throw failed(params)
            }
        }
    }

    /** Says the operation files are staged; the device imports them and moves to [newAnchor]. */
    fun finishedMetadata(newAnchor: String) = send("FinishedSyncingMetadata", linkedMapOf(
        "DataclassAnchors" to anchors(newAnchor),
        // 1: a delta, only the staged changes (2 would be a reset).
        "SyncTypes" to linkedMapOf("Media" to 1L, "Book" to 0L, "Keybag" to 1L),
    ))

    fun nextEvent(timeoutMs: Long = 300_000): Event {
        while (true) {
            val (command, params) = read(timeoutMs)
            when (command) {
                "AssetManifest" -> {
                    val media = ((params["AssetManifest"] as? Map<*, *>)?.get("Media") as? List<*>).orEmpty()
                    return Event.Manifest(media.mapNotNull { a ->
                        val m = a as? Map<*, *> ?: return@mapNotNull null
                        Asset(
                            id = m["AssetID"]?.toString() ?: return@mapNotNull null,
                            type = m["AssetType"] as? String ?: "",
                            parts = ((m["Variant"] as? Map<*, *>)?.get("AssetParts") as? Number)?.toLong() ?: 1L,
                        )
                    })
                }
                "Progress" -> return Event.Progress((params["OverallProgress"] as? Number)?.toDouble() ?: 0.0)
                "SyncFinished" -> return Event.Finished
                "SyncFailed" -> return Event.Failed((params["ErrorCode"] as? Number)?.toLong() ?: 0)
            }
        }
    }

    /** Reports an uploaded file; [path] is where the device should keep it (relative to the media root), "" for a cover. */
    fun fileComplete(assetId: String, path: String) =
        send("FileComplete", linkedMapOf("AssetID" to assetId, "Dataclass" to "Media", "AssetPath" to path))

    /** Declines a file the device asked for (16 = unavailable). */
    fun fileError(assetId: String, code: Long) = send("FileError", linkedMapOf(
        "AssetID" to assetId, "Dataclass" to "Media", "ErrorCode" to code, "ErrorIsVisible" to false))

    private fun send(command: String, params: Map<String, Any>?) {
        val msg = linkedMapOf<String, Any>("Session" to session, "Command" to command)
        if (params != null) msg["Params"] = params
        trace("atc -> $command")
        val body = BinaryPlistWriter.write(msg)
        conn.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.size).array() + body)
    }

    /** The next message's command and parameters. A Ping is answered here. */
    private fun read(timeoutMs: Long): Pair<String, Map<*, *>> {
        while (true) {
            val len = ByteBuffer.wrap(conn.readFully(4, timeoutMs)).order(ByteOrder.LITTLE_ENDIAN).int
            if (len < 0 || len > 64 shl 20) throw IOException("Bad sync message length $len")
            val msg = Plist.parse(conn.readFully(len, timeoutMs)) as? Map<*, *> ?: throw IOException("Sync message isn't a dictionary")
            val command = msg["Command"] as? String ?: throw IOException("Sync message without a Command")
            trace("atc <- $command" + ((msg["Params"] as? Map<*, *>)?.let { p -> " " + p.keys.joinToString(",") } ?: ""))
            if (command == "Ping") { send("Pong", null); continue }
            return command to ((msg["Params"] as? Map<*, *>) ?: emptyMap<String, Any>())
        }
    }

    private fun anchors(media: String) = linkedMapOf("Media" to media, "VoiceMemo" to "1")

    private fun failed(params: Map<*, *>): IOException {
        val code = (params["ErrorCode"] as? Number)?.toLong() ?: 0
        val why = when (code) {
            4L -> "it didn't accept the authorisation (Grappa)"
            9L -> "syncing is disallowed"
            12L -> "it wants a newer host version"
            else -> "no reason given"
        }
        return IOException("The device refused the sync (error $code: $why)")
    }

    companion object {
        const val SERVICE = "com.apple.atc"
        const val ERROR_UNAVAILABLE = 16L
    }
}
