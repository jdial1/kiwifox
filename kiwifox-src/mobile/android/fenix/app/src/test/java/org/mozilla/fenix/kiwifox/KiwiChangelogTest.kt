/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.kiwifox

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KiwiChangelogTest {
    @Test
    fun `releases become entries with changes and details, newest first`() {
        val json = """[
          {"tag_name":"build-202612200043","name":"KiwiFox build 202612200043 (Firefox 162.0.1)","published_at":"2026-12-20T01:11:13Z",
           "body":"KiwiFox build 202612200043 on Firefox 162.0.1.\n\nKiwiFox changes since build-202612200008:\n- Coding fonts\n  - Victor Mono and more download\n- Smaller fix"},
          {"tag_name":"build-202612211702","name":"KiwiFox build 202612211702 (Firefox 162.0.2)","published_at":"2026-12-21T17:31:14Z",
           "body":"KiwiFox build 202612211702 on Firefox 162.0.2.\n\nKiwiFox changes since build-202612200043:\n"},
          {"tag_name":"v1-draft","name":"x","draft":true,"body":""},
          {"tag_name":"not-a-build","name":"x","body":"- nope"}
        ]"""
        val entries = KiwiChangelog.parse(json)
        assertEquals(listOf(202612211702L, 202612200043L), entries.map { it.number })
        assertEquals("162.0.2", entries[0].firefox)
        assertEquals(emptyList<Pair<Int, String>>(), entries[0].changes)
        assertEquals(listOf(0 to "Coding fonts", 1 to "Victor Mono and more download", 0 to "Smaller fix"), entries[1].changes)
        // Firefox's own update is a note apart from KiwiFox's changes.
        assertEquals("Firefox updated to 162.0.2 (from 162.0.1)", KiwiChangelog.firefoxNote(entries[0], entries[1]))
        assertEquals("On Firefox 162.0.1", KiwiChangelog.firefoxNote(entries[1], null))
    }
}
