package org.webosarchive.lunacy.card

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.webosarchive.lunacy.core.TestPlatform
import java.io.File

/**
 * The media cache's generate (MediaIndex.generate), against db8 made from the files: a picture
 * with no thumbnail of its own gets a cacheEntry naming the extractfs path that makes it at the
 * size asked, on the album's record, and the answer is db8's merge's, as on the reference TouchPad.
 */
class MediaCacheTest {
    private lateinit var root: File
    private lateinit var bus: Bus

    private fun call(app: String, url: String, params: String): JSONObject {
        var reply: String? = null
        bus.call(app, url, params) { reply = it }
        val until = System.currentTimeMillis() + 5000
        while (reply == null && System.currentTimeMillis() < until) { TestPlatform.scheduler.idle(); Thread.sleep(5) }
        return JSONObject(reply ?: error("no reply from $url"))
    }

    /** The folder's album, once db8's first pass over the files (on its mirror thread) has made it. */
    private fun album(): JSONObject {
        val until = System.currentTimeMillis() + 5000
        while (true) {
            val r = call("com.palm.systemui", "palm://com.palm.db/find",
                JSONObject().put("query", JSONObject().put("from", MediaIndex.ALBUM)).toString())
            val a = r.optJSONArray("results") ?: JSONArray()
            (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.getString("path") == "/media/internal/shots" }?.let { return it }
            if (System.currentTimeMillis() > until) error("no album: $r")
            Thread.sleep(50)
        }
    }

    @Before fun setUp() {
        TestPlatform.install()
        root = createTempFile("webos", "").let { it.delete(); it.mkdirs(); it }
        File(root, "media/internal/shots").mkdirs()
        // A PNG has no EXIF thumbnail: its record's thumbnail is offset 0, length 0.
        File(root, "media/internal/shots/a b.png").writeBytes(ByteArray(64))
        bus = Bus()
        val db = Db8("com.palm.db", null).also { it.register(bus) }
        MediaIndex(root).attach(db, bus)
    }

    @After fun tearDown() { root.deleteRecursively() }

    @Test fun generatePutsAnExtractfsCacheEntryOnTheAlbum() {
        val before = album()
        val thumb = before.getJSONArray("thumbnails").getJSONObject(0)
        assertFalse(thumb.has("cacheEntry"))
        val r = call("com.palm.mojo-systemui", "palm://${MediaIndex.MEDIA_CACHE}/generate", JSONObject()
            .put("output", JSONObject().put("width", 63).put("height", 63).put("aspect", "outside").put("format", "jpeg"))
            .put("model", JSONObject().put("_id", before.getString("_id")).put("_rev", before.get("_rev"))
                .put("_kind", MediaIndex.ALBUM).put("thumbnails", before.getJSONArray("thumbnails")))
            .put("resources", JSONArray().put(JSONObject().put("thumbnail", thumb).put("path", "about:blank"))).toString())
        assertTrue(r.toString(), r.getBoolean("returnValue"))
        val after = album()
        assertEquals(after.getString("_id"), r.getJSONArray("results").getJSONObject(0).getString("id"))
        assertEquals(after.get("_rev").toString(), r.getJSONArray("results").getJSONObject(0).get("rev").toString())
        val entry = after.getJSONArray("thumbnails").getJSONObject(0).getJSONObject("cacheEntry")
        assertEquals("/var/luna/data/extractfs%2Fmedia%2Finternal%2Fshots%2Fa%20b.png::3:0:0:0:0:1:0:0:63:63:4", entry.getString("pathName"))
        assertEquals(listOf("outside", 63, 63), listOf(entry.get("aspect"), entry.get("width"), entry.get("height")))
    }

    @Test fun refusalsAsTheTouchPadAnswers() {
        val r = call("com.palm.mojo-systemui", "palm://${MediaIndex.MEDIA_CACHE}/generate", "{}")
        assertFalse(r.getBoolean("returnValue"))
        assertEquals(-9999, r.getInt("errorCode"))
        assertEquals("MojoService: no errorCode supplied generate requires resources", r.getString("errorText"))
    }
}
