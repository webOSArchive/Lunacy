package org.webosarchive.lunacy.card

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SmallFunctionsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun versions() {
        assertTrue(isNewerVersion("1.2.10", "1.2.9"))
        assertFalse(isNewerVersion("1.2.9", "1.2.10"))
        assertFalse(isNewerVersion("1.0", "1.0.0"))
        // A part that isn't a number counts as 0.
        assertFalse(isNewerVersion("1.0.1b", "1.0.0"))
    }

    @Test fun busRedactsSecrets() {
        assertEquals("""{"password":"…","user":"x"}""", Bus.redact("""{"password":"a\"b","user":"x"}"""))
        assertEquals("""{"accessToken" : "…"}""", Bus.redact("""{"accessToken" : "t"}"""))
        assertEquals("""{"url":"https://x/nativeclient?code=…&state=ab"}""", Bus.redact("""{"url":"https://x/nativeclient?code=1.AR-x_y&state=ab"}"""))
        assertEquals("""{"url":"http://127.0.0.1:5/#access_token=…&id_token=…"}""", Bus.redact("""{"url":"http://127.0.0.1:5/#access_token=a.b&id_token=c"}"""))
    }

    @Test fun busReplies() {
        assertTrue(Bus.privileged("com.palm.app.email"))
        assertFalse(Bus.privileged("org.webosarchive.x"))
        val e = JSONObject(Bus.error("x"))
        assertFalse(e.getBoolean("returnValue")); assertEquals(-1, e.getInt("errorCode")); assertEquals("x", e.getString("errorText"))
    }

    @Test fun androidCardsStage() {
        fun stage(shizuku: String?, running: Boolean = false, allowed: Boolean = false, refused: Boolean = false, attached: Boolean = false) =
            AndroidCards.stage(shizuku, running, allowed, refused, attached)
        assertEquals(AndroidCards.Stage.MISSING, stage(null))
        // Official Shizuku, and thedjchi's fork, are another Shizuku even when running and allowed.
        assertEquals(AndroidCards.Stage.OTHER, stage("13.6.0.r1086.2650830c", running = true, allowed = true, attached = true))
        assertEquals(AndroidCards.Stage.OTHER, stage("13.7.0-thedjchi"))
        assertEquals(AndroidCards.Stage.OTHER, stage(""))
        assertEquals(AndroidCards.Stage.STOPPED, stage("14.0.38-next"))
        assertEquals(AndroidCards.Stage.STOPPED, stage("14.0.38-beta-next", allowed = true))
        assertEquals(AndroidCards.Stage.ALLOW, stage("14.0.38-next", running = true))
        assertEquals(AndroidCards.Stage.REFUSED, stage("14.0.38-next", running = true, refused = true))
        assertEquals(AndroidCards.Stage.START, stage("14.0.38-next", running = true, allowed = true))
        assertEquals(AndroidCards.Stage.READY, stage("14.0.38-next", running = true, allowed = true, attached = true))
    }

    @Test fun lineSeparatorsAreEscapedForScripts() {
        assertEquals("a\\u2028b\\u2029c", jsSafe("a b c"))
    }

    private fun app(devices: String): File = tmp.newFolder().also {
        File(it, "metadata.json").writeText("""{"version":"1.0.0","devices":$devices}""")
    }

    @Test fun portability() {
        assertEquals(601, Portability.nappId(501))
        assertEquals(701, Portability.nappId(601))
        // A Pre3-only app on the TouchPad (PDL 601) runs as a Pre3: PDL 501 at 480 x 800.
        val d = Portability.emulate(app("[601]"), 601)!!
        assertEquals(501, d.id); assertEquals(480, d.width); assertEquals(800, d.height)
        assertNull(Portability.emulate(app("[701]"), 601))
        assertNull(Portability.emulate(tmp.newFolder(), 601))
    }
}
