package com.stridewell.app.util

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

object LegalLinks {

    const val TERMS = "https://scalloped-trail-216.notion.site/STRIDEWELL-TERMS-OF-SERVICE-33d06c0a85208020a9a2daa17a06a23b"
    const val PRIVACY = "https://scalloped-trail-216.notion.site/STRIDEWELL-PRIVACY-POLICY-33d06c0a852080bb9b10c3c801483bf8"

    private val linkStyles = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))

    /** The agreement line under the sign-up buttons. */
    fun notice(opening: String): AnnotatedString = buildAnnotatedString {
        append("$opening, you agree to our ")
        withLink(LinkAnnotation.Url(TERMS, linkStyles)) { append("Terms") }
        append(" and ")
        withLink(LinkAnnotation.Url(PRIVACY, linkStyles)) { append("Privacy Policy") }
    }
}
