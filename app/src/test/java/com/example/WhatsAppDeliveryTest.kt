package com.example

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.whatsapp.CustomWhatsAppTemplate
import com.example.whatsapp.WhatsAppClientDirectoryStore
import com.example.whatsapp.WhatsAppDeliveryManager
import com.example.whatsapp.WhatsAppDeliveryType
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
    fun case1_googleDriveDelivery_insertsDriveLinkAndLaunchesWhatsAppChat() {
        val driveLink = "https://drive.google.com/file/d/teaser123/view?usp=sharing"
        val message = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Niharika",
            projectName = "Wedding Teaser",
            template = WhatsAppMessageTemplate.TEASER_READY,
            driveLink = driveLink,
            deliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
        )

        assertTrue(message.contains(driveLink))
        assertTrue(message.contains("Hello Niharika,"))
        assertTrue(message.contains("Project: Wedding Teaser"))

        val result = WhatsAppDeliveryManager.launchWhatsAppDelivery(
            context = app,
            phoneDigits = "919876543210",
            message = message
        )
        assertTrue(result.isSuccess)
        assertEquals(WhatsAppLaunchMode.DIRECT_CHAT, result.getOrNull())

        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals("wa.me", startedIntent.data?.host)
        assertEquals("/919876543210", startedIntent.data?.path)
        assertEquals(message, startedIntent.data?.getQueryParameter("text"))
    }

    @Test
    fun case2_directVideoDelivery_sharesVideoDirectlyWithoutRequiringOrInsertingDriveLink() {
        val reelUri = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/901")
        val strayDriveLink = "https://drive.google.com/file/d/should_not_appear/view"

        // Even if a drive link string was previously entered, Direct Video mode must NEVER include it
        val message = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Riya",
            projectName = "Haldi Reel",
            template = WhatsAppMessageTemplate.REEL_READY,
            driveLink = strayDriveLink,
            deliveryType = WhatsAppDeliveryType.DIRECT_VIDEO
        )
        assertFalse(message.contains("drive.google.com"))
        assertFalse(message.contains("{drive_link}"))
        assertTrue(message.contains("Your reel is ready! \uD83C\uDFAC"))
        assertTrue(message.contains("Please find your video attached."))

        // Also check Drive-oriented template switched to Direct Video mode strips {drive_link} cleanly
        val approvalDirect = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Riya",
            projectName = "Haldi Reel",
            template = WhatsAppMessageTemplate.TEASER_READY,
            driveLink = strayDriveLink,
            deliveryType = WhatsAppDeliveryType.DIRECT_VIDEO
        )
        assertFalse(approvalDirect.contains("drive.google.com"))
        assertFalse(approvalDirect.contains("{drive_link}"))

        // Direct Video share intent must use ACTION_SEND chooser with video/*, EXTRA_STREAM, EXTRA_TEXT, and read grant
        val result = WhatsAppDeliveryManager.launchDirectVideoDelivery(
            context = app,
            videoUri = reelUri,
            message = message,
            phoneDigits = "919876543210"
        )
        assertTrue(result.isSuccess)
        assertEquals(WhatsAppLaunchMode.DIRECT_VIDEO_SHARE, result.getOrNull())

        val startedChooser = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedChooser)
        assertEquals(Intent.ACTION_CHOOSER, startedChooser.action)
        assertTrue((startedChooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        @Suppress("DEPRECATION")
        val targetIntent = startedChooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(targetIntent)
        assertEquals(Intent.ACTION_SEND, targetIntent!!.action)
        assertEquals("video/*", targetIntent.type)
        @Suppress("DEPRECATION")
        assertEquals(reelUri, targetIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals(message, targetIntent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("919876543210@s.whatsapp.net", targetIntent.getStringExtra("jid"))
        assertTrue((targetIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertNotNull(targetIntent.clipData)
        assertEquals(reelUri, targetIntent.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun case3_case4_case5_builtInTemplatesMatchExactRequestedCopyAndEmojis() {
        assertEquals(6, WhatsAppMessageTemplate.entries.size)

        // Case 3: Teaser Ready
        val teaserExpected = "Hello {client_name},\n\n" +
            "Your teaser is ready! \uD83C\uDFAC\n\n" +
            "Please download and watch it using the Google Drive link below.\n\n" +
            "{drive_link}\n\n" +
            "Thank you!"
        assertEquals(teaserExpected, WhatsAppMessageTemplate.TEASER_READY.templateText)

        // Case 4: Full Video Ready
        val fullVideoExpected = "Hello {client_name},\n\n" +
            "Your full wedding video is ready! \uD83C\uDFA5\n\n" +
            "You can download it using the Google Drive link below.\n\n" +
            "{drive_link}\n\n" +
            "Thank you for choosing us!"
        assertEquals(fullVideoExpected, WhatsAppMessageTemplate.FULL_VIDEO_READY.templateText)

        // Case 5: Reel Ready
        val reelExpected = "Hello {client_name},\n\n" +
            "Your reel is ready! \uD83C\uDFAC\n\n" +
            "Please find your video attached.\n\n" +
            "Thank you!"
        assertEquals(reelExpected, WhatsAppMessageTemplate.REEL_READY.templateText)

        // Video Delivery
        val videoDeliveryExpected = "Hello {client_name},\n\n" +
            "Your video is ready!\n\n" +
            "You can access and download it using the link below.\n\n" +
            "{drive_link}\n\n" +
            "Thank you!"
        assertEquals(videoDeliveryExpected, WhatsAppMessageTemplate.VIDEO_DELIVERY.templateText)
    }

    @Test
    fun case6_finalApprovalTemplate_matchesExactCopyWithZeroWatermarkOrChangeEncouragement() {
        val expectedFinalApproval = "Hello {client_name},\n\n" +
            "Your video is ready! \uD83C\uDFAC\n\n" +
            "Please watch it carefully and confirm once you are happy with the final edit.\n\n" +
            "Once we receive your confirmation, we will proceed with the final delivery.\n\n" +
            "Thank you!"
        assertEquals(expectedFinalApproval, WhatsAppMessageTemplate.FINAL_APPROVAL.templateText)

        // Verify ALL built-in templates strictly prohibit watermark & revision/change solicitation wording
        val forbiddenPhrases = listOf(
            "watermark",
            "remove watermark",
            "need any changes",
            "any changes",
            "revision",
            "let me know your feedback",
            "send feedback"
        )
        WhatsAppMessageTemplate.entries.forEach { template ->
            val lower = template.templateText.lowercase()
            forbiddenPhrases.forEach { phrase ->
                assertFalse(
                    "Template ${template.name} must never contain forbidden phrase '$phrase'",
                    lower.contains(phrase)
                )
            }
        }

        // Works with Google Drive Link delivery (appends Drive link cleanly)
        val link = "https://drive.google.com/file/d/final789/view"
        val withDrive = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Aman Deep",
            projectName = "Wedding Film",
            template = WhatsAppMessageTemplate.FINAL_APPROVAL,
            driveLink = link,
            deliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
        )
        assertTrue(withDrive.contains("Please watch it carefully and confirm once you are happy with the final edit."))
        assertTrue(withDrive.contains(link))

        // Works with Direct Video delivery (never appends Drive link)
        val directVideo = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Aman Deep",
            projectName = "Sangeet Reel",
            template = WhatsAppMessageTemplate.FINAL_APPROVAL,
            driveLink = link,
            deliveryType = WhatsAppDeliveryType.DIRECT_VIDEO
        )
        assertTrue(directVideo.contains("Once we receive your confirmation, we will proceed with the final delivery."))
        assertFalse(directVideo.contains("drive.google.com"))
    }

    @Test
    fun case7_clientNameAndProjectNamePopulatedCorrectlyAndHandledWhenBlank() {
        val populated = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "Siddharth",
            projectName = "Full Wedding Video",
            template = WhatsAppMessageTemplate.FULL_VIDEO_READY,
            driveLink = "https://drive.google.com/file/d/abc/view",
            deliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
        )
        assertTrue(populated.startsWith("Hello Siddharth,"))
        assertTrue(populated.contains("Project: Full Wedding Video"))
        assertFalse(populated.contains("{client_name}"))
        assertFalse(populated.contains("{project_name}"))

        // Blank client & project name must not leave broken punctuation like "Hello ,"
        val blankNames = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = "   ",
            projectName = "",
            template = WhatsAppMessageTemplate.REEL_READY,
            deliveryType = WhatsAppDeliveryType.DIRECT_VIDEO
        )
        assertTrue(blankNames.startsWith("Hello,"))
        assertFalse(blankNames.contains("Hello ,"))
        assertFalse(blankNames.contains("Project:"))
        assertFalse(blankNames.contains("{client_name}"))
    }

    @Test
    fun case8_editedMessagesArePreservedUntouchedWhenShared() {
        val editedMessage = "Hello Niharika,\n\nCustom edited note for your Teaser!\nhttps://drive.google.com/file/d/custom/view"

        // Drive link delivery preserves edited message verbatim
        val waIntent = WhatsAppDeliveryManager.buildWhatsAppIntent(
            phoneDigits = "919876543210",
            message = editedMessage
        )
        assertEquals(editedMessage, waIntent.data?.getQueryParameter("text"))

        // Direct video delivery preserves edited message verbatim
        val videoUri = Uri.parse("content://media/external/video/media/55")
        val chooser = WhatsAppDeliveryManager.buildDirectVideoShareIntent(
            videoUri = videoUri,
            message = editedMessage,
            phoneDigits = "919876543210"
        )
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(editedMessage, inner?.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun case9_customTemplatesPersistAcrossRestartsAndSupportEditDeleteAndPlaceholders() {
        val store1 = WhatsAppClientDirectoryStore(app)
        val saved = CustomWhatsAppTemplate(
            id = "tpl_prewedding",
            name = "Pre-Wedding Delivery",
            body = "Hello {client_name},\n\nYour {project_name} edit is ready!\n\n{drive_link}\n\nThank you!"
        )
        store1.saveCustomTemplate(saved)

        // Simulate app restart by creating a brand new store instance
        val storeAfterRestart = WhatsAppClientDirectoryStore(app)
        val loaded = storeAfterRestart.getCustomTemplates()
        assertEquals(1, loaded.size)
        assertEquals("Pre-Wedding Delivery", loaded.first().name)
        assertEquals(saved.body, loaded.first().body)

        // Placeholders fill properly for Google Drive Link delivery
        val drivePreview = WhatsAppDeliveryManager.composeCustomTemplateMessage(
            rawTemplate = loaded.first().body,
            clientName = "Umang",
            projectName = "Pre-Wedding Film",
            driveLink = "https://drive.google.com/drive/folders/pw123",
            deliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
        )
        assertTrue(drivePreview.contains("Hello Umang,"))
        assertTrue(drivePreview.contains("Your Pre-Wedding Film edit is ready!"))
        assertTrue(drivePreview.contains("https://drive.google.com/drive/folders/pw123"))

        // Direct Video mode strips {drive_link} cleanly from custom template too
        val reelPreview = WhatsAppDeliveryManager.composeCustomTemplateMessage(
            rawTemplate = loaded.first().body,
            clientName = "Umang",
            projectName = "Pre-Wedding Reel",
            driveLink = "https://drive.google.com/drive/folders/pw123",
            deliveryType = WhatsAppDeliveryType.DIRECT_VIDEO
        )
        assertTrue(reelPreview.contains("Hello Umang,"))
        assertTrue(reelPreview.contains("Your Pre-Wedding Reel edit is ready!"))
        assertFalse(reelPreview.contains("drive.google.com"))

        // Edit existing custom template and verify persistence
        storeAfterRestart.saveCustomTemplate(
            saved.copy(name = "Pre-Wedding VIP", body = "Hello {client_name},\n\nVIP {project_name} ready!")
        )
        val storeAfterEdit = WhatsAppClientDirectoryStore(app)
        assertEquals(1, storeAfterEdit.getCustomTemplates().size)
        assertEquals("Pre-Wedding VIP", storeAfterEdit.getCustomTemplates().first().name)

        // Delete custom template and verify removal persists
        storeAfterEdit.deleteCustomTemplate("tpl_prewedding")
        val storeAfterDelete = WhatsAppClientDirectoryStore(app)
        assertTrue(storeAfterDelete.getCustomTemplates().isEmpty())
    }

    @Test
    fun case10_existingWhatsAppAndWhatsAppBusinessChatSelectionAndPhoneNormalizationWork() {
        assertEquals("919876543210", WhatsAppDeliveryManager.normalizeWhatsAppDigits("9876543210"))
        assertEquals("919876543210", WhatsAppDeliveryManager.normalizeWhatsAppDigits("09876543210"))
        assertEquals("919876543210", WhatsAppDeliveryManager.normalizeWhatsAppDigits("+91 98765-43210"))
        assertEquals("14155552671", WhatsAppDeliveryManager.normalizeWhatsAppDigits("+1 (415) 555-2671"))
        assertNull(WhatsAppDeliveryManager.normalizeWhatsAppDigits(""))
        assertNull(WhatsAppDeliveryManager.normalizeWhatsAppDigits("12345"))
        assertNull(WhatsAppDeliveryManager.normalizeWhatsAppDigits("abc-def"))

        // Without saved phone number -> api.whatsapp.com picker
        val noPhoneIntent = WhatsAppDeliveryManager.buildWhatsAppIntent(
            phoneDigits = null,
            message = "Hello Niharika!"
        )
        assertEquals(Intent.ACTION_VIEW, noPhoneIntent.action)
        assertEquals("api.whatsapp.com", noPhoneIntent.data?.host)
        assertEquals("Hello Niharika!", noPhoneIntent.data?.getQueryParameter("text"))

        // Blank message rejected safely
        val failure = WhatsAppDeliveryManager.launchWhatsAppDelivery(
            context = app,
            phoneDigits = "919876543210",
            message = "   "
        )
        assertTrue(failure.isFailure)

        // Notes phone extraction remains read-only and accurate
        assertEquals(
            "+91 98765 43210",
            WhatsAppDeliveryManager.extractPhoneCandidate("Client phone: +91 98765 43210, urgent delivery")
        )
        assertEquals("", WhatsAppDeliveryManager.extractPhoneCandidate("Drive 4, 4K export"))
    }

    @Test
    fun case11_existingDriveLinkValidationSmartDefaultsAndLocalDirectoryPersistenceWork() {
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

        // Project-aware smart defaults: Reels -> DIRECT_VIDEO + REEL_READY; Teasers/Full Videos -> GOOGLE_DRIVE_LINK
        val reelProject = TrackerProject(
            id = "p_reel",
            client = "Riya",
            projectName = "Haldi Reel",
            status = ProjectStage.EDITED.name
        )
        assertEquals(WhatsAppDeliveryType.DIRECT_VIDEO, WhatsAppDeliveryManager.suggestDeliveryTypeForProject(reelProject))
        assertEquals(WhatsAppMessageTemplate.REEL_READY, WhatsAppDeliveryManager.suggestTemplateForProject(reelProject))

        val teaserProject = TrackerProject(
            id = "p_teaser",
            client = "Niharika",
            projectName = "Wedding Teaser",
            status = ProjectStage.EDITED.name
        )
        assertEquals(WhatsAppDeliveryType.GOOGLE_DRIVE_LINK, WhatsAppDeliveryManager.suggestDeliveryTypeForProject(teaserProject))
        assertEquals(WhatsAppMessageTemplate.TEASER_READY, WhatsAppDeliveryManager.suggestTemplateForProject(teaserProject))

        val fullProject = TrackerProject(
            id = "p_full",
            client = "Siddharth",
            projectName = "Full Wedding Video",
            status = ProjectStage.EDITED.name
        )
        assertEquals(WhatsAppDeliveryType.GOOGLE_DRIVE_LINK, WhatsAppDeliveryManager.suggestDeliveryTypeForProject(fullProject))
        assertEquals(WhatsAppMessageTemplate.FULL_VIDEO_READY, WhatsAppDeliveryManager.suggestTemplateForProject(fullProject))

        // Local client directory persistence (phone + project Drive link)
        val store = WhatsAppClientDirectoryStore(app)
        store.saveClientPhone("  Niharika Sharma  ", "+91 98765 43210")
        store.saveProjectDriveLink("proj_42", "https://drive.google.com/file/d/xyz/view")

        val reloadedStore = WhatsAppClientDirectoryStore(app)
        assertEquals("+91 98765 43210", reloadedStore.getClientPhone("niharika   sharma"))
        assertEquals("https://drive.google.com/file/d/xyz/view", reloadedStore.getProjectDriveLink("proj_42"))
    }
}
