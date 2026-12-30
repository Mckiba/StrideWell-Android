package com.stridewell.app.util

import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegalLinksTest {

    @Test
    fun `notice links to our own pages`() {
        val notice = LegalLinks.notice("By creating an account")
        val links = notice.getLinkAnnotations(0, notice.length)
            .map { notice.text.substring(it.start, it.end) to (it.item as LinkAnnotation.Url).url }

        assertEquals("By creating an account, you agree to our Terms and Privacy Policy", notice.text)
        assertEquals(listOf("Terms" to LegalLinks.TERMS, "Privacy Policy" to LegalLinks.PRIVACY), links)
        assertTrue(links.all { it.second.startsWith("https://scalloped-trail-216.notion.site/") })
    }
}
