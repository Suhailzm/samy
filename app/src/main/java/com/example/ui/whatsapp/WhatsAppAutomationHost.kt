package com.example.ui.whatsapp

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.FormatUtils
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.data.WorkflowTransitionRequest
import com.example.viewmodel.TrackerUiState
import com.example.viewmodel.TrackerViewModel
import com.example.whatsapp.*

/**
 * State holder & action coordinator for WhatsApp Business Smart Automation.
 * Shared across the native Compose workspace so every dialog, intent, share sheet,
 * and NotificationListenerService interaction remains 100% native Kotlin & Jetpack Compose.
 */
class WhatsAppAutomationController(
    private val context: Context,
    private val store: WhatsAppAutomationStore,
    private val viewModel: TrackerViewModel,
    private val launchVideoPicker: (TrackerProject) -> Unit
) {
    var clientPhones by mutableStateOf(store.getAllClientPhones())
        private set

    var isUserListenerEnabled by mutableStateOf(store.isListenerEnabledByUser())
        private set

    var isNotificationAccessGranted by mutableStateOf(WhatsAppBusinessLauncher.isNotificationListenerEnabled(context))
        private set

    var isBatteryUnrestricted by mutableStateOf(WhatsAppBusinessLauncher.isBatteryOptimizationIgnored(context))
        private set

    var isWhatsAppBusinessInstalled by mutableStateOf(WhatsAppBusinessLauncher.isWhatsAppBusinessInstalled(context))
        private set

    var showSettingsDialog by mutableStateOf(false)
    var activeProjectForSheet by mutableStateOf<TrackerProject?>(null)
    var pendingReturnSendConfirmation by mutableStateOf<PendingOutgoingSend?>(null)
    var activeSuggestionForReview by mutableStateOf<WhatsAppChangeSuggestion?>(null)
    var pendingCloseProject by mutableStateOf<TrackerProject?>(null)

    fun refreshSystemStatusAndPendingSend() {
        isNotificationAccessGranted = WhatsAppBusinessLauncher.isNotificationListenerEnabled(context)
        isBatteryUnrestricted = WhatsAppBusinessLauncher.isBatteryOptimizationIgnored(context)
        isWhatsAppBusinessInstalled = WhatsAppBusinessLauncher.isWhatsAppBusinessInstalled(context)
        isUserListenerEnabled = store.isListenerEnabledByUser()
        clientPhones = store.getAllClientPhones()

        // If user just returned from WhatsApp Business after "Send to Client", prompt confirmation
        val pending = store.getPendingOutgoingSend()
        if (pending != null) {
            val stillExists = viewModel.uiState.value.projects.any { it.id == pending.projectId }
            if (stillExists) {
                pendingReturnSendConfirmation = pending
            } else {
                store.clearPendingOutgoingSend()
            }
        }
    }

    fun getPhoneForClient(clientName: String): String {
        val key = WhatsAppAutomationStore.normalizeClientKey(clientName)
        return clientPhones[key].orEmpty()
    }

    fun saveClientPhone(clientName: String, phoneInput: String) {
        val cleaned = WhatsAppAutomationStore.sanitizeDisplayPhone(phoneInput)
        if (phoneInput.isNotBlank() && cleaned.isEmpty()) {
            viewModel.showMessage("Valid WhatsApp number dalein (kam se kam 7 digits).")
            return
        }
        clientPhones = store.saveClientPhone(clientName, phoneInput)
        viewModel.showMessage(
            if (cleaned.isNotEmpty()) "$clientName ka WhatsApp number save ho gaya"
            else "$clientName ka WhatsApp number hata diya gaya"
        )
    }

    fun updateUserListenerEnabled(enabled: Boolean) {
        store.setListenerEnabledByUser(enabled)
        isUserListenerEnabled = enabled
        if (!enabled) {
            WhatsAppSignalBus.clearAll()
            activeSuggestionForReview = null
            viewModel.showMessage("WhatsApp incoming detection band kar diya gaya")
        } else if (!WhatsAppBusinessLauncher.isNotificationListenerEnabled(context)) {
            viewModel.showMessage("Incoming detection ke liye Notification Access permission enable karein.")
        } else {
            viewModel.showMessage("WhatsApp Business incoming detection chalu hai")
        }
    }

    fun openSettings() {
        refreshSystemStatusAndPendingSend()
        showSettingsDialog = true
    }

    fun openProjectActions(project: TrackerProject) {
        activeProjectForSheet = project
    }

    fun openProjectActionsById(projectId: String) {
        val project = viewModel.uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        activeProjectForSheet = project
    }

    fun openClientChatOnly(rawPhone: String) {
        when (val result = WhatsAppBusinessLauncher.openClientChat(context, rawPhone)) {
            is WhatsAppLaunchResult.Opened -> {
                if (!result.usedWhatsAppBusiness) {
                    viewModel.showMessage("WhatsApp Business nahi mila; available WhatsApp app open kiya gaya.")
                }
            }
            is WhatsAppLaunchResult.Failed -> viewModel.showMessage(result.reason)
        }
    }

    fun openClientChatByName(clientName: String) {
        val phone = getPhoneForClient(clientName)
        if (phone.isBlank()) {
            viewModel.showMessage("$clientName ka WhatsApp number pehle save karein.")
            showSettingsDialog = true
            return
        }
        openClientChatOnly(phone)
    }

    /**
     * Outgoing Message Workflow:
     * Opens the client's WhatsApp Business conversation directly (never auto-sends) and arms
     * the return confirmation ("Did you send the project?") when the user returns to SAMYGRAPHER.
     */
    fun sendProjectToClientViaWhatsApp(project: TrackerProject, overridePhone: String = "") {
        val phone = overridePhone.ifBlank { getPhoneForClient(project.client) }
        if (phone.isBlank()) {
            activeProjectForSheet = project
            viewModel.showMessage("${project.client} ka WhatsApp number dalein aur Save karein.")
            return
        }
        val draft = "Hi ${project.client}, sharing update for ${project.projectName}."
        when (val result = WhatsAppBusinessLauncher.openClientChat(context, phone, draft)) {
            is WhatsAppLaunchResult.Opened -> {
                store.savePendingOutgoingSend(
                    PendingOutgoingSend(
                        projectId = project.id,
                        clientName = project.client,
                        projectName = project.projectName,
                        launchedAtMs = System.currentTimeMillis()
                    )
                )
                activeProjectForSheet = null
            }
            is WhatsAppLaunchResult.Failed -> viewModel.showMessage(result.reason)
        }
    }

    /**
     * Shares a project teaser/video using Android's zero-permission Photo Picker + Share Sheet.
     * Also arms return confirmation so returning to SAMYGRAPHER asks "Did you send the project?".
     */
    fun shareProjectVideo(project: TrackerProject) {
        activeProjectForSheet = null
        launchVideoPicker(project)
    }

    internal fun onVideoPickedForProject(project: TrackerProject, uri: android.net.Uri) {
        when (
            val result = WhatsAppBusinessLauncher.launchShareVideo(
                context = context,
                videoUri = uri,
                projectName = project.projectName,
                clientName = project.client,
                preferWhatsAppBusiness = false
            )
        ) {
            is WhatsAppLaunchResult.Opened -> {
                store.savePendingOutgoingSend(
                    PendingOutgoingSend(
                        projectId = project.id,
                        clientName = project.client,
                        projectName = project.projectName,
                        launchedAtMs = System.currentTimeMillis()
                    )
                )
            }
            is WhatsAppLaunchResult.Failed -> viewModel.showMessage(result.reason)
        }
    }

    fun confirmPendingProjectSent(dateIso: String, time24: String) {
        val pending = pendingReturnSendConfirmation ?: return
        val project = viewModel.uiState.value.projects.firstOrNull { it.id == pending.projectId }
        store.clearPendingOutgoingSend()
        pendingReturnSendConfirmation = null
        if (project == null) return

        val request = WorkflowTransitionRequest(
            project = project,
            targetStage = ProjectStage.CLIENT_KO_BHEJA,
            isDirectClose = false
        )
        viewModel.confirmWorkflowTransition(
            request = request,
            selectedDateIso = dateIso.ifBlank { FormatUtils.todayIso() },
            selectedTime24 = time24.ifBlank { FormatUtils.nowTime24() }
        ) {}
    }

    fun dismissPendingProjectSent() {
        store.clearPendingOutgoingSend()
        pendingReturnSendConfirmation = null
    }

    /**
     * Quick Action: Mark CHANGES_HO_GAYE with current date/time automatically while preserving
     * all previous change rounds in project history.
     */
    fun quickMarkChangesDone(project: TrackerProject) {
        activeProjectForSheet = null
        val request = WorkflowTransitionRequest(
            project = project,
            targetStage = ProjectStage.CHANGES_HO_GAYE,
            isDirectClose = false
        )
        viewModel.confirmWorkflowTransition(
            request = request,
            selectedDateIso = FormatUtils.todayIso(),
            selectedTime24 = FormatUtils.nowTime24()
        ) {}
    }

    fun requestCloseProject(project: TrackerProject) {
        activeProjectForSheet = null
        pendingCloseProject = project
    }

    fun confirmCloseProject(dateIso: String, time24: String) {
        val project = pendingCloseProject ?: return
        val isDirect = project.stageEnum().canDirectClose()
        val request = WorkflowTransitionRequest(
            project = project,
            targetStage = ProjectStage.PROJECT_CLOSE,
            isDirectClose = isDirect
        )
        viewModel.confirmWorkflowTransition(
            request = request,
            selectedDateIso = dateIso.ifBlank { FormatUtils.todayIso() },
            selectedTime24 = time24.ifBlank { FormatUtils.nowTime24() }
        ) {
            pendingCloseProject = null
        }
    }

    fun confirmSuggestionChangesGiven(
        suggestion: WhatsAppChangeSuggestion,
        project: TrackerProject,
        dateIso: String,
        time24: String
    ) {
        val request = WorkflowTransitionRequest(
            project = project,
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            isDirectClose = false
        )
        viewModel.confirmWorkflowTransition(
            request = request,
            selectedDateIso = dateIso.ifBlank { FormatUtils.todayIso() },
            selectedTime24 = time24.ifBlank { FormatUtils.nowTime24() },
            allowAdditionalChangeRound = true
        ) {
            WhatsAppSignalBus.dismiss(suggestion.id)
            activeSuggestionForReview = null
        }
    }

    fun dismissSuggestion(suggestion: WhatsAppChangeSuggestion) {
        WhatsAppSignalBus.dismiss(suggestion.id)
        if (activeSuggestionForReview?.id == suggestion.id) {
            activeSuggestionForReview = null
        }
    }

    fun openNotificationAccessSettings() {
        runCatching {
            context.startActivity(WhatsAppBusinessLauncher.buildNotificationListenerSettingsIntent())
        }.onFailure {
            viewModel.showMessage("Android Settings mein Notification Access open karein.")
        }
    }

    fun openBatterySettings() {
        runCatching {
            context.startActivity(WhatsAppBusinessLauncher.buildBatterySettingsIntent(context))
        }.onFailure {
            viewModel.showMessage("App Info -> Battery settings mein Unrestricted select karein.")
        }
    }
}

@Composable
fun rememberWhatsAppAutomationController(
    userId: String,
    viewModel: TrackerViewModel
): Pair<WhatsAppAutomationController, List<WhatsAppChangeSuggestion>> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val rawSignals by WhatsAppSignalBus.signals.collectAsStateWithLifecycle()

    var pendingVideoProject by remember { mutableStateOf<TrackerProject?>(null) }
    val store = remember(context, userId) { WhatsAppAutomationStore(context, userId) }

    val controllerHolder = remember { mutableStateOf<WhatsAppAutomationController?>(null) }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val project = pendingVideoProject
        pendingVideoProject = null
        if (uri != null && project != null) {
            controllerHolder.value?.onVideoPickedForProject(project, uri)
        }
    }

    val controller = remember(context, store, viewModel) {
        WhatsAppAutomationController(
            context = context,
            store = store,
            viewModel = viewModel,
            launchVideoPicker = { project ->
                pendingVideoProject = project
                videoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            }
        ).also { controllerHolder.value = it }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                controller.refreshSystemStatusAndPendingSend()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val suggestions = remember(rawSignals, uiState.projects, controller.clientPhones, controller.isUserListenerEnabled) {
        if (!controller.isUserListenerEnabled) {
            emptyList()
        } else {
            rawSignals.mapNotNull { raw ->
                WhatsAppNotificationAnalyzer.analyze(
                    notification = raw,
                    projects = uiState.projects,
                    clientPhones = controller.clientPhones
                )
            }
        }
    }

    return controller to suggestions
}

@Composable
fun WhatsAppAutomationOverlays(
    controller: WhatsAppAutomationController,
    suggestions: List<WhatsAppChangeSuggestion>,
    state: TrackerUiState,
    isSubmitting: Boolean
) {
    val knownClients = remember(state.projects) {
        state.projects
            .map { it.client.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { WhatsAppAutomationStore.normalizeClientKey(it) }
            .sortedBy { it.lowercase() }
    }

    controller.activeProjectForSheet?.let { project ->
        // Resolve freshest snapshot of project from live state
        val liveProject = state.projects.firstOrNull { it.id == project.id } ?: project
        ProjectWhatsAppDialog(
            project = liveProject,
            savedPhone = controller.getPhoneForClient(liveProject.client),
            isSubmitting = isSubmitting,
            onSaveClientPhone = controller::saveClientPhone,
            onOpenChatOnly = controller::openClientChatOnly,
            onSendToClientWhatsApp = { p, phone -> controller.sendProjectToClientViaWhatsApp(p, phone) },
            onShareVideoTeaser = controller::shareProjectVideo,
            onQuickMarkChangesDone = controller::quickMarkChangesDone,
            onRequestCloseProject = controller::requestCloseProject,
            onDismiss = { controller.activeProjectForSheet = null }
        )
    }

    controller.pendingReturnSendConfirmation?.let { pending ->
        ConfirmProjectSentDialog(
            pending = pending,
            isSubmitting = isSubmitting,
            onConfirmSent = controller::confirmPendingProjectSent,
            onNotSent = controller::dismissPendingProjectSent
        )
    }

    controller.activeSuggestionForReview?.let { suggestion ->
        WhatsAppSuggestionReviewDialog(
            suggestion = suggestion,
            isSubmitting = isSubmitting,
            onConfirmChangesGiven = { project, dateIso, time24 ->
                controller.confirmSuggestionChangesGiven(suggestion, project, dateIso, time24)
            },
            onOpenClientWhatsApp = controller::openClientChatByName,
            onDismiss = { controller.dismissSuggestion(suggestion) }
        )
    }

    controller.pendingCloseProject?.let { project ->
        val liveProject = state.projects.firstOrNull { it.id == project.id } ?: project
        QuickCloseProjectDialog(
            project = liveProject,
            isSubmitting = isSubmitting,
            onConfirmClose = controller::confirmCloseProject,
            onDismiss = { controller.pendingCloseProject = null }
        )
    }

    if (controller.showSettingsDialog) {
        WhatsAppAutomationSettingsDialog(
            isWhatsAppBusinessInstalled = controller.isWhatsAppBusinessInstalled,
            isUserToggleEnabled = controller.isUserListenerEnabled,
            isNotificationAccessGranted = controller.isNotificationAccessGranted,
            isBatteryUnrestricted = controller.isBatteryUnrestricted,
            knownClients = knownClients,
            clientPhones = controller.clientPhones,
            pendingSuggestionsCount = suggestions.size,
            onToggleUserEnabled = controller::updateUserListenerEnabled,
            onOpenNotificationAccessSettings = controller::openNotificationAccessSettings,
            onOpenBatterySettings = controller::openBatterySettings,
            onSaveClientPhone = controller::saveClientPhone,
            onOpenSuggestions = {
                suggestions.firstOrNull()?.let { controller.activeSuggestionForReview = it }
            },
            onDismiss = { controller.showSettingsDialog = false }
        )
    }
}
