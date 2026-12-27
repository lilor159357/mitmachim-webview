package top.mitmachim.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {

    @Test
    fun allowsMitmachimRootAndSubdomains() {
        assertTrue(UrlPolicy.isAllowedUrl("https://mitmachim.top/"))
        assertTrue(UrlPolicy.isAllowedUrl("https://mitmachim.top"))
        assertTrue(UrlPolicy.isAllowedUrl("https://mitmachim.top/topic/12345/בדיקה"))
        assertTrue(UrlPolicy.isAllowedUrl("https://www.mitmachim.top/login"))
        assertTrue(UrlPolicy.isAllowedUrl("https://cdn.mitmachim.top/assets/logo.png"))
        assertTrue(UrlPolicy.isAllowedUrl("HTTPS://MITMACHIM.TOP/"))
        assertTrue(UrlPolicy.isAllowedUrl("https://mitmachim.top:443/recent"))
        assertTrue(UrlPolicy.isAllowedUrl("http://mitmachim.top/"))
    }

    @Test
    fun blocksSpoofedAndExternalUrls() {
        assertFalse(UrlPolicy.isAllowedUrl("https://evil-mitmachim.top/"))
        assertFalse(UrlPolicy.isAllowedUrl("https://mitmachim.top.evil.com/"))
        assertFalse(UrlPolicy.isAllowedUrl("https://mitmachim.top@evil.com/"))
        assertFalse(UrlPolicy.isAllowedUrl("https://user:pass@mitmachim.top/"))
        assertFalse(UrlPolicy.isAllowedUrl("https://mitmachim.top\\@evil.com/"))
        assertFalse(UrlPolicy.isAllowedUrl("https://example.com/?next=https://mitmachim.top"))
        assertFalse(UrlPolicy.isAllowedUrl("https://google.com"))
        assertFalse(UrlPolicy.isAllowedUrl("javascript:alert(1)"))
        assertFalse(UrlPolicy.isAllowedUrl("file:///etc/passwd"))
        assertFalse(UrlPolicy.isAllowedUrl("data:text/html,<h1>hi</h1>"))
        assertFalse(UrlPolicy.isAllowedUrl("intent://mitmachim.top#Intent;scheme=https;end"))
        assertFalse(UrlPolicy.isAllowedUrl("https:mitmachim.top"))
        assertFalse(UrlPolicy.isAllowedUrl(""))
        assertFalse(UrlPolicy.isAllowedUrl(null))
    }

    @Test
    fun decidesNavigationProperly() {
        assertEquals(
            UrlPolicy.LinkDecision.ALLOW_INTERNAL,
            UrlPolicy.decideNavigation("https://mitmachim.top/categories", isMainFrame = true)
        )
        assertEquals(
            UrlPolicy.LinkDecision.ALLOW_INTERNAL,
            UrlPolicy.decideNavigation("about:blank", isMainFrame = true)
        )
        assertEquals(
            UrlPolicy.LinkDecision.OPEN_EXTERNAL_OR_BLOCK,
            UrlPolicy.decideNavigation("https://example.com/page", isMainFrame = true)
        )
        assertEquals(
            UrlPolicy.LinkDecision.BLOCK_SILENTLY,
            UrlPolicy.decideNavigation("https://example.com/iframe", isMainFrame = false)
        )
        assertEquals(
            UrlPolicy.LinkDecision.BLOCK_SILENTLY,
            UrlPolicy.decideNavigation("javascript:void(0)", isMainFrame = true)
        )
        assertEquals(
            UrlPolicy.LinkDecision.BLOCK_WITH_NOTICE,
            UrlPolicy.decideNavigation("mailto:test@example.com", isMainFrame = true)
        )
        assertEquals(
            UrlPolicy.LinkDecision.BLOCK_WITH_NOTICE,
            UrlPolicy.decideNavigation("intent://scan/#Intent;end", isMainFrame = true)
        )
    }

    @Test
    fun upgradesInternalHttpToHttps() {
        assertEquals(
            "https://mitmachim.top/recent?page=1",
            UrlPolicy.upgradeToHttpsIfInternal("http://mitmachim.top/recent?page=1")
        )
        assertEquals(
            "http://example.com/",
            UrlPolicy.upgradeToHttpsIfInternal("http://example.com/")
        )
    }
}
