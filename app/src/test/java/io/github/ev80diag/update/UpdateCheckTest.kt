package io.github.ev80diag.update

import io.github.ev80diag.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test fun parse_tagWithV() {
        val r = UpdateCheck.parse("""{"tag_name":"v0.6.0","html_url":"https://github.com/Teemuxx/ev80-diag/releases/tag/v0.6.0","name":"x"}""")!!
        assertEquals("0.6.0", r.version)
        assertEquals("https://github.com/Teemuxx/ev80-diag/releases/tag/v0.6.0", r.url)
    }

    @Test fun parse_garbage_null() {
        assertNull(UpdateCheck.parse("<html>not found</html>"))
        assertNull(UpdateCheck.parse("""{"message":"Not Found"}"""))
        assertNull(UpdateCheck.parse(""))
    }

    @Test fun parse_onlyGithubLinks() =
        assertNull("a link to some other site is never offered", UpdateCheck.parse("""{"tag_name":"v9.9.9","html_url":"https://evil.example/x"}"""))

    @Test fun isNewer() {
        assertTrue(UpdateCheck.isNewer("0.5.0", "0.5.1"))
        assertFalse(UpdateCheck.isNewer("0.5.0", "0.5.0"))
        assertTrue(UpdateCheck.isNewer("0.5.0-dev", "0.5.0"))
        assertFalse(UpdateCheck.isNewer("0.10.0", "0.9.9"))
        assertTrue(UpdateCheck.isNewer("0.9.9", "0.10.0"))
        assertFalse(UpdateCheck.isNewer("0.5.0", "x"))
        assertFalse(UpdateCheck.isNewer("0.5.0", "0.4.9"))
        assertTrue(UpdateCheck.isNewer("0.5", "0.5.1"))
    }

    @Test fun due_offOrRecent_false() {
        assertFalse(UpdateCheck.due(false, 0, 10 * UpdateCheck.DAY_MS))
        assertFalse(UpdateCheck.due(true, 1_000, 1_000 + UpdateCheck.DAY_MS - 1))
    }

    @Test fun due_after24h_true() = assertTrue(UpdateCheck.due(true, 1_000, 1_000 + UpdateCheck.DAY_MS))

    @Test fun hint_dismissedOrOlder_isNull() {
        assertEquals("0.6.0", UpdateCheck.hint("0.5.0", "0.6.0", "https://github.com/x", dismissed = null)?.version)
        assertNull(UpdateCheck.hint("0.5.0", "0.6.0", "https://github.com/x", dismissed = "0.6.0"))
        assertNull(UpdateCheck.hint("0.6.0", "0.6.0", "https://github.com/x", dismissed = null))
        assertNull(UpdateCheck.hint("0.5.0", null, null, null))
    }

    @Test fun defaultSetting_isOff() = assertFalse(AppSettings.UPDATE_CHECK_DEFAULT)
}
