package com.example.viewmodel

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.quickupdate.QuickUpdateEntry
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

private fun TrackerProject.matchesNormalizedQuery(q: String): Boolean =
    q.isEmpty() ||
        driveNumber.contains(q, ignoreCase = true) ||
        client.contains(q, ignoreCase = true) ||
        projectName.contains(q, ignoreCase = true) ||
        notes.contains(q, ignoreCase = true) ||
        editDate.contains(q, ignoreCase = true) ||
        editedDate.contains(q, ignoreCase = true) ||
        editedAt.contains(q, ignoreCase = true) ||
        sentToClientAt.contains(q, ignoreCase = true) ||
        changesRequestedAt.contains(q, ignoreCase = true) ||
        changesDoneAt.contains(q, ignoreCase = true) ||
        closedAt.contains(q, ignoreCase = true)

internal fun computeStageCounts(projects: List<TrackerProject>): Map<ProjectStage?, Int> {
    val counts = LinkedHashMap<ProjectStage?, Int>(ProjectStage.entries.size + 1)
    counts[null] = projects.size
    for (stage in ProjectStage.entries) {
        counts[stage] = 0
    }
    for (project in projects) {
        val stage = project.stageEnum()
        counts[stage] = (counts[stage] ?: 0) + 1
    }
    return counts
}

internal fun computeCommonEditedProjects(
    projects: List<TrackerProject>,
    searchQuery: String
): List<TrackerProject> {
    val q = searchQuery.trim()
    val sorted = FormatUtils.sortEditedProjectsNewestFirst(projects)
    return if (q.isEmpty()) sorted else sorted.filter { it.matchesNormalizedQuery(q) }
}

internal fun computeGeneralProjects(
    projects: List<TrackerProject>,
    selectedStageFilter: ProjectStage?,
    searchQuery: String
): List<TrackerProject> {
    if (selectedStageFilter == ProjectStage.EDITED) return emptyList()
    val q = searchQuery.trim()
    val seenIds = HashSet<String>(projects.size)
    val result = ArrayList<TrackerProject>(projects.size)
    for (p in projects) {
        if (!seenIds.add(p.id)) continue
        val stage = p.stageEnum()
        val matchesStage = if (selectedStageFilter == null) {
            stage != ProjectStage.EDITED
        } else {
            stage == selectedStageFilter
        }
        if (matchesStage && p.matchesNormalizedQuery(q)) {
            result.add(p)
        }
    }
    return result
}

internal fun computeFilteredShoots(
    shoots: List<TrackerShoot>,
    searchQuery: String
): List<TrackerShoot> {
    val q = searchQuery.trim()
    if (q.isEmpty()) return shoots
    return shoots.filter { s ->
        s.client.contains(q, ignoreCase = true) ||
            s.functionName.contains(q, ignoreCase = true) ||
            s.venue.contains(q, ignoreCase = true) ||
            s.styleEnum().label.contains(q, ignoreCase = true) ||
            s.durationEnum().label.contains(q, ignoreCase = true) ||
            s.notes.contains(q, ignoreCase = true) ||
            s.shootDate.contains(q, ignoreCase = true)
    }
}

internal fun computeFilteredPayments(
    payments: List<TrackerPayment>,
    searchQuery: String
): List<TrackerPayment> {
    val q = searchQuery.trim()
    if (q.isEmpty()) return payments
    return payments.filter { pay ->
        pay.note.contains(q, ignoreCase = true) ||
            pay.date.contains(q, ignoreCase = true) ||
            pay.categoryEnum().label.contains(q, ignoreCase = true)
    }
}

@Immutable
data class TrackerUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val projects: List<TrackerProject> = emptyList(),
    val shoots: List<TrackerShoot> = emptyList(),
    val payments: List<TrackerPayment> = emptyList(),
    val privacySettings: PrivacyLockSettings = PrivacyLockSettings(),
    val dashboard: DashboardMetrics = DashboardMetrics(),
    val monthlyEditingReport: EditingPeriodLedgerReport? = null,
    val editingAccountSummary: EditingAccountSummary = EditingAccountSummary(),
    val editingAudit: EditingAccountingAudit = EditingAccountingAudit(),
    val paymentBadges: Map<String, PaymentBadgeStatus> = emptyMap(),
    val searchQuery: String = "",
    val selectedStageFilter: ProjectStage? = null, // null = "Sab"
    val currentCalendarMonth: YearMonthFilter = YearMonthFilter.currentMonth(),
    val selectedMonthFilter: YearMonthFilter? = currentCalendarMonth, // defaults automatically to current calendar month; null = "All Months"
    val availableMonths: List<YearMonthFilter> = emptyList(),
    val availableYears: List<Int> = emptyList(),
    val dateRangeStart: String = "",
    val dateRangeEnd: String = "",
    val dateRangeSummary: DateRangeSummary? = null,
    val amountsUnlocked: Boolean = false,
    val stageCounts: Map<ProjectStage?, Int> = computeStageCounts(projects),
    val commonEditedProjects: List<TrackerProject> = computeCommonEditedProjects(projects, searchQuery),
    val generalProjects: List<TrackerProject> = computeGeneralProjects(projects, selectedStageFilter, searchQuery),
    val filteredShoots: List<TrackerShoot> = computeFilteredShoots(shoots, searchQuery),
    val filteredPayments: List<TrackerPayment> = computeFilteredPayments(payments, searchQuery)
) {
    val isDateRangeActive: Boolean
        get() = dateRangeSummary?.isValidRange == true

    val isViewingCurrentMonth: Boolean
        get() = selectedMonthFilter == currentCalendarMonth

    val showGeneralProjectsSection: Boolean
        get() = selectedStageFilter != ProjectStage.EDITED

    val showCommonEditedSection: Boolean
        get() = selectedStageFilter == ProjectStage.EDITED ||
            (selectedStageFilter == null && commonEditedProjects.isNotEmpty())
}

private data class PeriodFilterCriteria(
    val monthFilter: YearMonthFilter?,
    val currentCalendarMonth: YearMonthFilter,
    val dateRangeStart: String,
    val dateRangeEnd: String
)

private data class ComputedFirestoreData(
    val projects: List<TrackerProject>,
    val shoots: List<TrackerShoot>,
    val payments: List<TrackerPayment>,
    val privacy: PrivacyLockSettings,
    val allTimeDashboard: DashboardMetrics,
    val dedupedProjects: List<TrackerProject>
)

private data class ScopedPeriodData(
    val data: ComputedFirestoreData,
    val criteria: PeriodFilterCriteria,
    val monthlyData: MonthlyDashboardData,
    val availableMonths: List<YearMonthFilter>,
    val availableYears: List<Int>,
    val rangeSummary: DateRangeSummary?,
    val activeProjectsForList: List<TrackerProject>,
    val activeStageCounts: Map<ProjectStage?, Int>,
    val sortedEditedProjects: List<TrackerProject>
)

class TrackerViewModel(
    private val repository: TrackerRepository,
    private val currentUserId: String,
    initialUser: FirebaseUser,
    private val todayIsoProvider: () -> String = { FormatUtils.todayIso() }
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    var searchQueryInput by mutableStateOf("")
        private set
    private val _selectedStageFilter = MutableStateFlow<ProjectStage?>(null)
    private val _currentCalendarMonth = MutableStateFlow(YearMonthFilter.currentMonth(todayIsoProvider()))
    private val _selectedMonthFilter = MutableStateFlow<YearMonthFilter?>(_currentCalendarMonth.value)
    private var userPinnedCustomMonth: Boolean = false
    private val _dateRangeStart = MutableStateFlow("")
    private val _dateRangeEnd = MutableStateFlow("")
    private val _amountsUnlocked = MutableStateFlow(false)
    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _streamError = MutableStateFlow<String?>(null)
    private val inFlightItemIds = mutableSetOf<String>()
    private var lastPaymentFingerprint: String = ""
    private var lastPaymentSavedAtMs: Long = 0L
    private var autoLockJob: Job? = null
    private var latestAutoLockSeconds: Int = 60
    private var lastActivityResetMs: Long = 0L

    init {
        viewModelScope.launch {
            try {
                repository.ensureUserProfile(initialUser)
            } catch (e: Exception) {
                val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
                if (fsEx != null) {
                    _streamError.value = friendlyFirestoreMessage(fsEx, "Cloud profile sync fail hua.")
                }
            }
        }
    }

    override fun onCleared() {
        autoLockJob?.cancel()
        autoLockJob = null
        super.onCleared()
    }

    private fun <T> Flow<T>.guardStream(fallback: T): Flow<T> = catch { e ->
        val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
        _streamError.value = if (fsEx != null) {
            friendlyFirestoreMessage(fsEx, "Cloud data sync mein problem aayi.")
        } else {
            e.localizedMessage ?: "Cloud data sync mein problem aayi."
        }
        emit(fallback)
    }

    @Volatile
    private var lastLoadedData: ComputedFirestoreData? = null

    /**
     * Stage 1: Heavy dataset calculations (dashboard totals, payment badge allocation, stage counts,
     * and Edited newest-first sort) run off the main thread ONLY when Firestore collections change.
     */
    private val computedFirestoreFlow: Flow<ComputedFirestoreData?> = combine(
        repository.observeProjects(currentUserId).guardStream(emptyList()),
        repository.observeShoots(currentUserId).guardStream(emptyList()),
        repository.observePayments(currentUserId).guardStream(emptyList()),
        repository.observePrivacyLockSettings(currentUserId).guardStream(PrivacyLockSettings(userId = currentUserId))
    ) { projects, shoots, payments, privacy ->
        latestAutoLockSeconds = privacy.autoLockSeconds.coerceIn(10, 3600)
        val dedupedProjects = projects.distinctBy { it.id }
        val allTimeMetrics = FormatUtils.computeDashboardMetrics(dedupedProjects, shoots, payments)
        ComputedFirestoreData(
            projects = dedupedProjects,
            shoots = shoots,
            payments = payments,
            privacy = privacy,
            allTimeDashboard = allTimeMetrics,
            dedupedProjects = dedupedProjects
        )
    }
        .onEach { data -> lastLoadedData = data }
        .flowOn(Dispatchers.Default)

    private val periodCriteriaFlow: Flow<PeriodFilterCriteria> = combine(
        _selectedMonthFilter,
        _currentCalendarMonth,
        _dateRangeStart,
        _dateRangeEnd
    ) { monthFilter, currentCalMonth, rangeStart, rangeEnd ->
        PeriodFilterCriteria(
            monthFilter = monthFilter,
            currentCalendarMonth = currentCalMonth,
            dateRangeStart = rangeStart,
            dateRangeEnd = rangeEnd
        )
    }

    /**
     * Stage 2a: Monthly Dashboard & Date Range computation off the main thread.
     * Re-runs ONLY when Firestore data or period filters change — never on search keystrokes.
     */
    private val scopedPeriodFlow: Flow<Pair<PeriodFilterCriteria, ScopedPeriodData?>> = combine(
        computedFirestoreFlow.onStart { emit(lastLoadedData) },
        periodCriteriaFlow
    ) { data, criteria ->
        if (data == null) {
            criteria to null
        } else {
            val monthlyData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
                projects = data.dedupedProjects,
                shoots = data.shoots,
                payments = data.payments,
                monthFilter = criteria.monthFilter
            )
            val availableMonths = ProjectFilterAndInvoice.availableDashboardMonths(
                projects = data.dedupedProjects,
                shoots = data.shoots,
                payments = data.payments,
                currentMonth = criteria.currentCalendarMonth
            )
            val availableYears = ProjectFilterAndInvoice.availableProjectYears(
                projects = data.dedupedProjects,
                todayIso = todayIsoProvider(),
                shoots = data.shoots,
                payments = data.payments
            )
            val rangeSummary = if (criteria.dateRangeStart.isNotBlank() || criteria.dateRangeEnd.isNotBlank()) {
                ProjectFilterAndInvoice.computeDateRangeSummary(
                    projects = data.dedupedProjects,
                    payments = data.payments,
                    startDateIso = criteria.dateRangeStart,
                    endDateIso = criteria.dateRangeEnd,
                    shoots = data.shoots,
                    dashboard = data.allTimeDashboard
                )
            } else {
                null
            }
            val activeProjectsForList = if (rangeSummary?.isValidRange == true) {
                rangeSummary.projects
            } else {
                monthlyData.projects
            }
            val activeStageCounts = computeStageCounts(activeProjectsForList)
            val sortedEdited = FormatUtils.sortEditedProjectsNewestFirst(activeProjectsForList)

            criteria to ScopedPeriodData(
                data = data,
                criteria = criteria,
                monthlyData = monthlyData,
                availableMonths = availableMonths,
                availableYears = availableYears,
                rangeSummary = rangeSummary,
                activeProjectsForList = activeProjectsForList,
                activeStageCounts = activeStageCounts,
                sortedEditedProjects = sortedEdited
            )
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Stage 2b: Lightweight search/stage filtering and UI state assembly.
     * Typing into search only filters already-computed lists and never recomputes dashboard/period totals.
     */
    val uiState: StateFlow<TrackerUiState> = combine(
        scopedPeriodFlow,
        _searchQuery,
        _selectedStageFilter,
        _amountsUnlocked,
        _streamError
    ) { (criteria, scoped), query, stageFilter, unlocked, streamErr ->
        if (scoped == null) {
            TrackerUiState(
                isLoading = streamErr == null,
                errorMessage = streamErr,
                searchQuery = query,
                selectedStageFilter = stageFilter,
                currentCalendarMonth = criteria.currentCalendarMonth,
                selectedMonthFilter = criteria.monthFilter,
                dateRangeStart = criteria.dateRangeStart,
                dateRangeEnd = criteria.dateRangeEnd,
                amountsUnlocked = unlocked
            )
        } else {
            val q = query.trim()
            val commonEdited = if (q.isEmpty()) {
                scoped.sortedEditedProjects
            } else {
                scoped.sortedEditedProjects.filter { it.matchesNormalizedQuery(q) }
            }

            val general = if (stageFilter == ProjectStage.EDITED) {
                emptyList()
            } else {
                scoped.activeProjectsForList.filter { p ->
                    val stage = p.stageEnum()
                    val matchesStage = if (stageFilter == null) {
                        stage != ProjectStage.EDITED
                    } else {
                        stage == stageFilter
                    }
                    matchesStage && p.matchesNormalizedQuery(q)
                }
            }

            val shootsFiltered = computeFilteredShoots(scoped.monthlyData.shoots, q)
            val paymentsFiltered = computeFilteredPayments(scoped.monthlyData.payments, q)

            TrackerUiState(
                isLoading = false,
                errorMessage = streamErr,
                projects = scoped.data.projects,
                shoots = scoped.data.shoots,
                payments = scoped.data.payments,
                privacySettings = scoped.data.privacy,
                dashboard = scoped.monthlyData.dashboard,
                monthlyEditingReport = scoped.monthlyData.editingPeriodReport,
                editingAccountSummary = scoped.monthlyData.editingAccountSummary,
                editingAudit = scoped.monthlyData.editingAudit,
                paymentBadges = scoped.monthlyData.paymentBadges,
                searchQuery = query,
                selectedStageFilter = stageFilter,
                currentCalendarMonth = criteria.currentCalendarMonth,
                selectedMonthFilter = criteria.monthFilter,
                availableMonths = scoped.availableMonths,
                availableYears = scoped.availableYears,
                dateRangeStart = criteria.dateRangeStart,
                dateRangeEnd = criteria.dateRangeEnd,
                dateRangeSummary = scoped.rangeSummary,
                amountsUnlocked = unlocked,
                stageCounts = scoped.activeStageCounts,
                commonEditedProjects = commonEdited,
                generalProjects = general,
                filteredShoots = shootsFiltered,
                filteredPayments = paymentsFiltered
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = TrackerUiState(
                isLoading = true,
                currentCalendarMonth = _currentCalendarMonth.value,
                selectedMonthFilter = _selectedMonthFilter.value
            )
        )

    /**
     * Checks the current device calendar date and automatically switches the Monthly Dashboard
     * whenever a new calendar month begins (without touching or modifying any historical data).
     */
    fun refreshCalendarMonthIfNeeded() {
        val latestMonth = YearMonthFilter.currentMonth(todayIsoProvider())
        val previousCalendarMonth = _currentCalendarMonth.value
        if (latestMonth != previousCalendarMonth) {
            _currentCalendarMonth.value = latestMonth
            if (!userPinnedCustomMonth || _selectedMonthFilter.value == previousCalendarMonth) {
                _selectedMonthFilter.value = latestMonth
                userPinnedCustomMonth = false
            }
        }
    }

    fun updateSearchQuery(query: String) {
        if (searchQueryInput == query && _searchQuery.value == query) return
        searchQueryInput = query
        _searchQuery.value = query
        recordUserActivity()
    }

    fun selectStageFilter(stage: ProjectStage?) {
        if (_selectedStageFilter.value == stage) return
        _selectedStageFilter.value = stage
        recordUserActivity()
    }

    /**
     * Switches the Monthly Dashboard to a selected Month & Year (or All Months when null).
     * Strictly read-only — never modifies or deletes any saved record.
     */
    fun selectMonthFilter(filter: YearMonthFilter?) {
        val target = filter
        userPinnedCustomMonth = (target != _currentCalendarMonth.value)
        if (_selectedMonthFilter.value != target) {
            _selectedMonthFilter.value = target
        }
        if (target != null && (_dateRangeStart.value.isNotBlank() || _dateRangeEnd.value.isNotBlank())) {
            _dateRangeStart.value = ""
            _dateRangeEnd.value = ""
        }
        recordUserActivity()
    }

    fun selectCurrentMonth() {
        refreshCalendarMonthIfNeeded()
        selectMonthFilter(_currentCalendarMonth.value)
    }

    fun stepDashboardMonth(deltaMonths: Int) {
        if (deltaMonths == 0) return
        val base = _selectedMonthFilter.value ?: _currentCalendarMonth.value
        selectMonthFilter(base.plusMonths(deltaMonths))
    }

    /**
     * Updates the custom Start Date and End Date filter; results & invoice summary update automatically.
     * Strictly read-only — preserves the active monthly dashboard and never modifies saved records.
     */
    fun updateDateRange(startIso: String, endIso: String) {
        val cleanStart = startIso.trim()
        val cleanEnd = endIso.trim()
        if (_dateRangeStart.value == cleanStart && _dateRangeEnd.value == cleanEnd) return
        _dateRangeStart.value = cleanStart
        _dateRangeEnd.value = cleanEnd
        recordUserActivity()
    }

    fun clearDateRange() {
        if (_dateRangeStart.value.isEmpty() && _dateRangeEnd.value.isEmpty()) return
        _dateRangeStart.value = ""
        _dateRangeEnd.value = ""
        if (_selectedMonthFilter.value == null && !userPinnedCustomMonth) {
            _selectedMonthFilter.value = _currentCalendarMonth.value
        }
        recordUserActivity()
    }

    fun buildInvoiceForSelectedRange(clientFilter: String? = null): InvoiceData? {
        val state = uiState.value
        if (!state.isDateRangeActive) return null
        return ProjectFilterAndInvoice.buildInvoiceData(
            projects = state.projects,
            payments = state.payments,
            startDateIso = state.dateRangeStart,
            endDateIso = state.dateRangeEnd,
            clientFilter = clientFilter,
            shoots = state.shoots,
            dashboard = state.dashboard
        )
    }

    fun unlockAmounts() {
        _amountsUnlocked.value = true
        restartInactivityTimer(force = true)
    }

    fun lockAmounts() {
        autoLockJob?.cancel()
        autoLockJob = null
        lastActivityResetMs = 0L
        _amountsUnlocked.value = false
    }

    fun recordUserActivity() {
        if (_amountsUnlocked.value) {
            restartInactivityTimer(force = false)
        }
    }

    private fun restartInactivityTimer(force: Boolean) {
        val now = System.currentTimeMillis()
        // Throttle timer resets to at most once every 2 seconds to prevent coroutine churn while typing/scrolling
        if (!force && autoLockJob?.isActive == true && (now - lastActivityResetMs) < 2_000L) {
            return
        }
        lastActivityResetMs = now
        autoLockJob?.cancel()
        val seconds = latestAutoLockSeconds.coerceIn(10, 3600)
        autoLockJob = viewModelScope.launch {
            delay(seconds * 1000L)
            _amountsUnlocked.value = false
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun saveProject(project: TrackerProject, onDone: () -> Unit) {
        runFormAction(
            successMsg = if (project.id.isBlank()) "Naya project add ho gaya" else "Project update ho gaya",
            onDone = onDone
        ) {
            repository.saveProject(currentUserId, project)
        }
    }

    fun deleteProject(projectId: String) {
        runItemAction(itemKey = "project_$projectId", successMsg = "Project delete ho gaya") {
            repository.deleteProject(currentUserId, projectId)
        }
    }

    /**
     * Confirms ANY status-changing workflow action (Edited, Client ko bheja, Client ne changes diye,
     * Changes ho gaye, Project close, or Seedha close) with the user-selected actual date & time.
     * - Prevents duplicate status updates.
     * - Preserves all previous workflow step timestamps and full history.
     * - Never substitutes the current click time when another date/time was selected.
     */
    fun confirmWorkflowTransition(
        request: WorkflowTransitionRequest,
        selectedDateIso: String,
        selectedTime24: String,
        allowAdditionalChangeRound: Boolean = false,
        onDone: () -> Unit
    ) {
        val updated = FormatUtils.applyWorkflowTransition(
            project = request.project,
            targetStage = request.targetStage,
            selectedDateIso = selectedDateIso,
            selectedTime24 = selectedTime24,
            isDirectClose = request.isDirectClose,
            allowAdditionalChangeRound = allowAdditionalChangeRound
        ) ?: run {
            onDone()
            return
        }
        val displayTs = FormatUtils.formatDateTimeDisplay(updated.timestampForStage(request.targetStage))
        val successMsg = if (request.isDirectClose) {
            "Seedha close ho gaya ($displayTs)"
        } else {
            "${request.targetStage.label} ($displayTs)"
        }
        runFormAction(
            successMsg = successMsg,
            onDone = onDone
        ) {
            repository.saveProject(currentUserId, updated)
        }
    }

    /**
     * Undoes the current workflow stage back to the immediately previous stage while restoring
     * that previous stage's original saved date & time and keeping all historical records intact.
     */
    fun revertProjectStage(project: TrackerProject) {
        val (updated, prev) = FormatUtils.applyWorkflowUndo(project) ?: return
        val restoredRaw = updated.timestampForStage(prev)
        val msg = if (restoredRaw.isNotBlank()) {
            "Wapas: ${prev.label} (${FormatUtils.formatDateTimeDisplay(restoredRaw)})"
        } else {
            "Wapas: ${prev.label}"
        }
        runItemAction(itemKey = "project_${project.id}", successMsg = msg) {
            repository.saveProject(currentUserId, updated)
        }
    }

    /**
     * Applies one or multiple confirmed Quick Update entries (from Voice or Quick Batch mode)
     * in a single session:
     * - Chains sequential updates targeting the same project so multi-round changes are preserved.
     * - Records actual dates/times and full history in existing Firestore paths.
     * - Automatically recalculates Monthly Dashboard totals & earnings with zero duplicates.
     */
    fun applyQuickBatchUpdates(
        entries: List<QuickUpdateEntry>,
        onDone: (appliedCount: Int) -> Unit
    ) {
        val ready = entries.filter { it.isReadyToApply }
        if (ready.isEmpty()) {
            _snackbarMessage.value = "Confirm karne ke liye kam se kam ek valid update select karein."
            return
        }
        if (_isSubmitting.value) return
        recordUserActivity()

        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val liveById = uiState.value.projects.associateBy { it.id }.toMutableMap()
                val updatedOrder = LinkedHashMap<String, TrackerProject>()
                var appliedTransitions = 0

                for (entry in ready) {
                    val current = liveById[entry.selectedProjectId] ?: continue
                    val targetStage = entry.targetStage ?: continue
                    val isDirect = entry.isDirectClose ||
                        (targetStage == ProjectStage.PROJECT_CLOSE && current.stageEnum().canDirectClose())
                    val nextProject = FormatUtils.applyWorkflowTransition(
                        project = current,
                        targetStage = targetStage,
                        selectedDateIso = entry.dateIso.ifBlank { FormatUtils.todayIso() },
                        selectedTime24 = entry.time24.ifBlank { FormatUtils.nowTime24() },
                        isDirectClose = isDirect,
                        allowAdditionalChangeRound = true
                    ) ?: continue

                    liveById[current.id] = nextProject
                    updatedOrder[current.id] = nextProject
                    appliedTransitions++
                }

                for (updated in updatedOrder.values) {
                    repository.saveProject(currentUserId, updated)
                }

                _snackbarMessage.value = when (appliedTransitions) {
                    0 -> "Koi naya status change apply nahi hua."
                    1 -> "1 project update save ho gaya"
                    else -> "$appliedTransitions quick updates save ho gaye"
                }
                onDone(appliedTransitions)
            } catch (e: Exception) {
                val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
                _snackbarMessage.value = if (fsEx != null) {
                    friendlyFirestoreMessage(fsEx, "Quick update save nahi ho saka.")
                } else {
                    e.localizedMessage ?: "Quick update save nahi ho saka."
                }
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun saveShoot(shoot: TrackerShoot, onDone: () -> Unit) {
        runFormAction(
            successMsg = if (shoot.id.isBlank()) "Shoot add ho gaya" else "Shoot update ho gaya",
            onDone = onDone
        ) {
            repository.saveShoot(currentUserId, shoot)
        }
    }

    fun deleteShoot(shootId: String) {
        runItemAction(itemKey = "shoot_$shootId", successMsg = "Shoot delete ho gaya") {
            repository.deleteShoot(currentUserId, shootId)
        }
    }

    fun savePayment(payment: TrackerPayment, onDone: () -> Unit) {
        val nowMs = System.currentTimeMillis()
        val fingerprint = "${payment.categoryEnum().name}|${FormatUtils.roundMoney(payment.amount)}|${payment.date.trim()}|${payment.note.trim().lowercase()}"
        if (payment.id.isBlank() &&
            fingerprint == lastPaymentFingerprint &&
            (nowMs - lastPaymentSavedAtMs) < 5_000L
        ) {
            _snackbarMessage.value = "Same payment abhi save ho chuka hai (duplicate rok diya gaya)."
            onDone()
            return
        }
        runFormAction(
            successMsg = if (payment.id.isBlank()) "Payment save ho gaya" else "Payment update ho gaya",
            onDone = {
                if (payment.id.isBlank()) {
                    lastPaymentFingerprint = fingerprint
                    lastPaymentSavedAtMs = System.currentTimeMillis()
                }
                onDone()
            }
        ) {
            repository.savePayment(currentUserId, payment)
        }
    }

    fun deletePayment(paymentId: String) {
        runItemAction(itemKey = "payment_$paymentId", successMsg = "Payment delete ho gaya") {
            repository.deletePayment(currentUserId, paymentId)
        }
    }

    fun savePrivacySettings(
        pinHash: String,
        biometricEnabled: Boolean,
        autoLockSeconds: Int,
        onDone: () -> Unit = {}
    ) {
        latestAutoLockSeconds = autoLockSeconds.coerceIn(10, 3600)
        val alreadyExists = uiState.value.privacySettings.createdAt != null
        runFormAction(successMsg = "Lock settings save ho gayi", onDone = onDone) {
            repository.savePrivacyLockSettings(
                uid = currentUserId,
                pinHash = pinHash,
                biometricEnabled = biometricEnabled,
                autoLockSeconds = latestAutoLockSeconds,
                alreadyExists = alreadyExists
            )
        }
        if (_amountsUnlocked.value) {
            restartInactivityTimer(force = true)
        }
    }

    fun buildBackupJson(): String {
        val state = uiState.value
        return repository.buildBackupJson(state.projects, state.shoots, state.payments)
    }

    fun exportBackupJsonAsync(onReady: (String) -> Unit) {
        val state = uiState.value
        viewModelScope.launch {
            val json = repository.buildBackupJsonAsync(state.projects, state.shoots, state.payments)
            onReady(json)
        }
    }

    fun restoreBackupJson(
        rawJson: String,
        replaceExisting: Boolean,
        onDone: () -> Unit
    ) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val summary = repository.restoreBackupJson(currentUserId, rawJson, replaceExisting)
                _snackbarMessage.value =
                    "Backup restore hua: ${summary.projectsRestored} projects, ${summary.shootsRestored} shoots, ${summary.paymentsRestored} payments"
                onDone()
            } catch (e: Exception) {
                val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
                _snackbarMessage.value = if (fsEx != null) {
                    friendlyFirestoreMessage(fsEx, "Backup restore fail hua.")
                } else {
                    e.localizedMessage ?: "Invalid backup JSON format."
                }
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    /**
     * Permanently wipes all work records (projects, shoots, payments, workflow/status history)
     * for the currently authenticated user ONLY after verified Fingerprint/PIN authentication
     * and explicit final confirmation. Preserves login session and Security PIN settings.
     */
    fun wipeAllUserData(
        authVerified: Boolean,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!authVerified) {
            val msg = "Security verification is required before wiping data."
            onError(msg)
            _snackbarMessage.value = msg
            return
        }
        if (_isSubmitting.value) return

        val signedInUid = Firebase.auth.currentUser?.uid
        if (signedInUid.isNullOrBlank() || signedInUid != currentUserId) {
            val msg = "Authenticated user session is required to delete data."
            onError(msg)
            _snackbarMessage.value = msg
            return
        }

        recordUserActivity()
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                repository.wipeAllUserData(signedInUid)
                // Clear stale UI filters, errors, and in-flight trackers; Firestore streams auto-refresh to empty/₹0
                searchQueryInput = ""
                _searchQuery.value = ""
                _selectedStageFilter.value = null
                _currentCalendarMonth.value = YearMonthFilter.currentMonth(todayIsoProvider())
                _selectedMonthFilter.value = _currentCalendarMonth.value
                userPinnedCustomMonth = false
                _dateRangeStart.value = ""
                _dateRangeEnd.value = ""
                _streamError.value = null
                inFlightItemIds.clear()
                _snackbarMessage.value = "All application data has been successfully deleted."
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: WipeTransactionException) {
                val errMsg = e.message ?: "Data delete nahi ho saka. Dobara try karein."
                onError(errMsg)
                _snackbarMessage.value = errMsg
            } catch (e: Exception) {
                val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
                val errMsg = if (fsEx != null) {
                    friendlyFirestoreMessage(fsEx, "Data delete nahi ho saka. Internet check karke dobara try karein.")
                } else {
                    e.localizedMessage ?: "Data delete nahi ho saka. Dobara try karein."
                }
                onError(errMsg)
                _snackbarMessage.value = errMsg
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    private fun runFormAction(
        successMsg: String,
        onDone: () -> Unit = {},
        block: suspend () -> Unit
    ) {
        if (_isSubmitting.value) return
        recordUserActivity()
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                block()
                _snackbarMessage.value = successMsg
                onDone()
            } catch (e: Exception) {
                val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
                _snackbarMessage.value = if (fsEx != null) {
                    friendlyFirestoreMessage(fsEx, "Action fail ho gaya. Dobara try karein.")
                } else {
                    e.localizedMessage ?: "Action fail ho gaya. Dobara try karein."
                }
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    private fun runItemAction(
        itemKey: String,
        successMsg: String,
        block: suspend () -> Unit
    ) {
        if (!inFlightItemIds.add(itemKey)) return
        recordUserActivity()
        viewModelScope.launch {
            try {
                block()
                _snackbarMessage.value = successMsg
            } catch (e: Exception) {
                val fsEx = (e as? FirebaseFirestoreException) ?: (e.cause as? FirebaseFirestoreException)
                _snackbarMessage.value = if (fsEx != null) {
                    friendlyFirestoreMessage(fsEx, "Action fail ho gaya. Dobara try karein.")
                } else {
                    e.localizedMessage ?: "Action fail ho gaya. Dobara try karein."
                }
            } finally {
                inFlightItemIds.remove(itemKey)
            }
        }
    }
}
