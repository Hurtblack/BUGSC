package com.euedrc.bugsc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ProfileLayoutPolicyTest {
    private val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/layout/fragment_profile.xml"))

    private fun nodes(root: Element) = root.getElementsByTagName("*").let { nodes ->
        (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun view(id: String) = nodes(document.documentElement).single { it.getAttribute("android:id") == "@+id/$id" }

    private fun assertContains(container: String, vararg ids: String) {
        val children = nodes(view(container))
        ids.forEach { id -> assertTrue("$id in $container", view(id) in children) }
    }

    @Test fun rsiCardGroupsIdentityBothAmountsReferralAndIndependentSignOut() {
        assertContains("container_rsi_profile", "tv_rsi_name", "btn_rsi_details", "btn_rsi_logout",
            "tv_rsi_spent", "tv_rsi_pledge", "tv_rsi_referral", "btn_rsi_copy")
        assertEquals("账号资料", view("btn_rsi_details").getAttribute("android:text"))
    }

    @Test fun scmIdentityKeepsAccountActionsMetricsDetailsAndSignInTogether() {
        assertContains("container_scm_profile", "btn_scm_changepw", "btn_scm_logout", "container_scm_metrics",
            "btn_scm_details", "container_scm_detail_rows", "container_scm_signin")
    }

    @Test fun scmMetricsHeadingHasWidthInItsVerticalContainer() {
        val section = view("container_scm_metrics")
        val title = nodes(section).single { it.getAttribute("android:text") == "交易指标" }
        assertEquals("vertical", section.getAttribute("android:orientation"))
        assertEquals("match_parent", title.getAttribute("android:layout_width"))
    }

    @Test fun servicesKeepSeparateActionsAndMessageBadge() {
        for (id in listOf("btn_profile_warehouse", "btn_scm_orders", "btn_scm_transactions", "btn_scm_messages")) {
            assertEquals("@style/ProfileAccountRow", view(id).getAttribute("style"))
            assertEquals("true", view(id).getAttribute("android:focusable"))
        }
        assertContains("btn_scm_messages", "tv_scm_messages_badge")
    }

    @Test fun legalDocumentsStayTogetherUnderAbout() {
        assertContains("container_legal", "row_privacy", "row_agreement", "row_disclaimer")
        assertEquals("gone", view("container_legal").getAttribute("android:visibility"))
    }
}
