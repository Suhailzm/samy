package com.example

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.whatsapp.WhatsAppClientDirectoryStore
import com.example.whatsapp.WhatsAppDeliveryManager
import com.example.whatsapp.WhatsAppLaunchMode
import com.example.whatsapp.WhatsAppMessageTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhatsAppDeliveryTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("samygrapher_whatsapp_delivery_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun templates_matchExactRequestedCopyAndEmojis() {
        assertEquals(5, WhatsAppMessageTemplate.entries.size)

        assertTrue(WhatsAppMessageTemplate.TEASER_READY.body.contains("Your teaser is ready! \uD83C\uDFAC"))
        assertTrue(WhatsAppMessageTemplate.TEASER_READY.body.contains("For the best quality, kindly download the video before watching."))

        assertTrue(WhatsAppMessageTemplate.FULL_VIDEO_READY.body.contains("Your full video is ready! \uD83C\uDFA5"))
        assertTrue(WhatsAppMessageTemplate.FULL_VIDEO_READY.body.contains("For the best viewing experience and original quality, kindly download the video."))

        assertTrue(WhatsAppMessageTemplate.REELS_READY.body.contains("Your reels are ready!"))
        assertTrue(WhatsAppMessageTemplate.REELS_READY.body.contains("Please check and download them using the Google Drive link below."))

        assertTrue(WhatsAppMessageTemplate.CHANGES_COMPLETED.body.contains("The requested changes have been completed."))
        assertTrue(WhatsAppMessageTemplate.CHANGES_COMPLETED.body.contains("Please check the updated video using the Google Drive link below."))

        assertTrue(WhatsAppMessageTemplate.PREVIEW_SENT.body.contains("Your video preview is ready."))
        assertTrue(WhatsAppMessageTemplate.PREVIEW_SENT.body.contains("Please check it using the link below and let me know your feedback."))
    }

    @Test
    fun composeDeliveryMessage_includesClientProjectTemplateAndDriveLink() {
        val link = "https://drive.google.com/file/d/abc123XYZ/view?usp=sharing"
        val message = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Niharika",
            projectName = "Wedding Teaser",
            template = WhatsAppMessageTemplate.TEASER_READY,
            driveLink = link
        )

        assertTrue(message.startsWith("Hi Niharika,"))
        assertTrue(message.contains("Project: Wedding Teaser"))
        assertTrue(message.contains(WhatsAppMessageTemplate.TEASER_READY.body))
        assertTrue(message.contains("Google Drive Link:\n$link"))
    }

    @Test
    fun suggestTemplateForProject_picksBestDefaultByStageAndTitle() {
        val changesDoneProject = TrackerProject(
            id = "p1",
            client = "Umang",
            projectName = "Wedding Teaser",
            status = ProjectStage.CHANGES_HO_GAYE.name
        )
        assertEquals(
            WhatsAppMessageTemplate.CHANGES_COMPLETED,
            WhatsAppDeliveryManager.suggestTemplateForProject(changesDoneProject)
        )

        val reelsProject = TrackerProject(
            id = "p2",
            client = "Riya",
            projectName = "Haldi Reels",
            status = ProjectStage.EDITED.name
        )
        assertEquals(
            WhatsAppMessageTemplate.REELS_READY,
            WhatsAppDeliveryManager.suggestTemplateForProject(reelsProject)
        )

        val fullVideoProject = TrackerProject(
            id = "p3",
            client = "Siddharth",
            projectName = "Full Wedding Video",
            status = ProjectStage.EDITED.name
        )
        assertEquals(
            WhatsAppMessageTemplate.FULL_VIDEO_READY,
            WhatsAppDeliveryManager.suggestTemplateForProject(fullVideoProject)
        )

        val previewProject = TrackerProject(
            id = "p4",
            client = "Aman",
            projectName = "Promo Cut",
            status = ProjectStage.CLIENT_KO_BHEJA.name
        )
        assertEquals(
            WhatsAppMessageTemplate.PREVIEW_SENT,
            WhatsAppDeliveryManager.suggestTemplateForProject(previewProject)
        )
    }

    @Test
    fun normalizeWhatsAppDigits_handlesIndianAndInternationalFormats() {
        assertEquals("919876543210", WhatsAppDeliveryManager.normalizeWhatsAppDigits("9876543210"))
        assertEquals("919876543210", WhatsAppDeliveryManager.normalizeWhatsAppDigits("09876543210"))
        assertEquals("919876543210", WhatsAppDeliveryManager.normalizeWhatsAppDigits("+91 98765-43210"))
        assertEquals("14155552671", WhatsAppDeliveryManager.normalizeWhatsAppDigits("+1 (415) 555-2671"))
        assertNull(WhatsAppDeliveryManager.normalizeWhatsAppDigits(""))
        assertNull(WhatsAppDeliveryManager.normalizeWhatsAppDigits("12345"))
        assertNull(WhatsAppDeliveryManager.normalizeWhatsAppDigits("abc-def"))
    }

    @Test
    fun extractPhoneCandidate_readsExistingPhoneFromNotesWithoutMutatingNotes() {
        assertEquals(
            "+91 98765 43210",
            WhatsAppDeliveryManager.extractPhoneCandidate("Client phone: +91 98765 43210, urgent delivery")
        )
        assertEquals("", WhatsAppDeliveryManager.extractPhoneCandidate("Drive 4, 4K export"))
    }

    @Test
    fun validateDriveLink_acceptsHttpsDriveAndFlagsInsecureOrMalformedLinks() {
        val driveCheck = WhatsAppDeliveryManager.validateDriveLink("https://drive.google.com/drive/folders/12345")
        assertTrue(driveCheck.isValid)
        assertTrue(driveCheck.isGoogleDriveLink)
        assertNull(driveCheck.warningMessage)

        val nonHttps = WhatsAppDeliveryManager.validateDriveLink("http://drive.google.com/file/d/123")
        assertFalse(nonHttps.isValid)
        assertNotNull(nonHttps.warningMessage)

        val empty = WhatsAppDeliveryManager.validateDriveLink("   ")
        assertTrue(empty.isValid)
        assertFalse(empty.isGoogleDriveLink)
    }

    @Test
    fun buildWhatsAppIntent_targetsOfficialWaMeDeepLinkWithEncodedMessage() {
        val intentWithPhone = WhatsAppDeliveryManager.buildWhatsAppIntent(
            phoneDigits = "919876543210",
            message = "Hi Niharika,\nYour teaser is ready!"
        )
        assertEquals(Intent.ACTION_VIEW, intentWithPhone.action)
        val uri = intentWithPhone.data
        assertNotNull(uri)
        assertEquals("https", uri!!.scheme)
        assertEquals("wa.me", uri.host)
        assertEquals("/919876543210", uri.path)
        assertEquals("Hi Niharika,\nYour teaser is ready!", uri.getQueryParameter("text"))

        val intentWithoutPhone = WhatsAppDeliveryManager.buildWhatsAppIntent(
            phoneDigits = null,
            message = "Hi Niharika!"
        )
        assertEquals(Intent.ACTION_VIEW, intentWithoutPhone.action)
        assertEquals("api.whatsapp.com", intentWithoutPhone.data?.host)
        assertEquals("Hi Niharika!", intentWithoutPhone.data?.getQueryParameter("text"))
    }

    @Test
    fun launchWhatsAppDelivery_startsRealActionViewIntentAndRejectsBlankMessage() {
        val failure = WhatsAppDeliveryManager.launchWhatsAppDelivery(
            context = app,
            phoneDigits = "919876543210",
            message = "   "
        )
        assertTrue(failure.isFailure)

        val result = WhatsAppDeliveryManager.launchWhatsAppDelivery(
            context = app,
            phoneDigits = "919876543210",
            message = "Hi Niharika, Your teaser is ready!"
        )
        assertTrue(result.isSuccess)
        assertEquals(WhatsAppLaunchMode.DIRECT_CHAT, result.getOrNull())

        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals("wa.me", startedIntent.data?.host)
        assertEquals("/919876543210", startedIntent.data?.path)
    }

    @Test
    fun clientDirectoryStore_savesAndLoadsPhoneAndDriveLinkLocally() {
        val store = WhatsAppClientDirectoryStore(app)
        store.saveClientPhone("  Niharika Sharma  ", "+91 98765 43210")
        store.saveProjectDriveLink("proj_42", "https://drive.google.com/file/d/xyz/view")

        // Case-insensitive and whitespace-normalized client lookup
        assertEquals("+91 98765 43210", store.getClientPhone("niharika   sharma"))
        assertEquals("https://drive.google.com/file/d/xyz/view", store.getProjectDriveLink("proj_42"))
    }
}
