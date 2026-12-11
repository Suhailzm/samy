package com.example.data

import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

data class BackupRestoreSummary(
    val projectsRestored: Int,
    val shootsRestored: Int,
    val paymentsRestored: Int
)

data class WipeDataSummary(
    val projectsDeleted: Int,
    val shootsDeleted: Int,
    val paymentsDeleted: Int
)

class TrackerRepository(private val db: FirebaseFirestore) {

    private fun userDoc(uid: String) = db.collection("users").document(uid)
    private fun projectsCol(uid: String) = userDoc(uid).collection("projects")
    private fun shootsCol(uid: String) = userDoc(uid).collection("shoots")
    private fun paymentsCol(uid: String) = userDoc(uid).collection("payments")
    private fun privacyLockDoc(uid: String) = userDoc(uid).collection("settings").document("privacy_lock")

    suspend fun ensureUserProfile(user: FirebaseUser) {
        val docRef = userDoc(user.uid)
        val path = "users/${user.uid}"
        try {
            val snapshot = docRef.get().await()
            val displayName = user.displayName?.takeIf { it.isNotBlank() }?.take(120) ?: "Studio Owner"
            val email = user.email?.takeIf { it.isNotBlank() }?.take(200) ?: "owner@samygrapher.app"
            val photoUrl = user.photoUrl?.toString()?.take(1000)

            if (!snapshot.exists()) {
                val payload = mutableMapOf<String, Any>(
                    "userId" to user.uid,
                    "displayName" to displayName,
                    "email" to email,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!photoUrl.isNullOrBlank()) {
                    payload["photoUrl"] = photoUrl
                }
                docRef.set(payload).await()
            } else {
                val existingName = snapshot.getString("displayName").orEmpty()
                val existingEmail = snapshot.getString("email").orEmpty()
                val existingPhoto = snapshot.getString("photoUrl").orEmpty()
                val targetPhoto = photoUrl.orEmpty()
                // Skip redundant write if profile fields haven't changed
                if (existingName != displayName || existingEmail != email || (targetPhoto.isNotBlank() && existingPhoto != targetPhoto)) {
                    val updates = mutableMapOf<String, Any>(
                        "displayName" to displayName,
                        "email" to email,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (targetPhoto.isNotBlank()) {
                        updates["photoUrl"] = targetPhoto
                    }
                    docRef.update(updates).await()
                }
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            throw e
        }
    }

    fun observeProjects(uid: String): Flow<List<TrackerProject>> = callbackFlow {
        val path = "users/$uid/projects"
        val registration = projectsCol(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(TrackerProject::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
                trySend(list)
            }
        awaitClose { registration.remove() }
    }.distinctUntilChanged()

    fun observeShoots(uid: String): Flow<List<TrackerShoot>> = callbackFlow {
        val path = "users/$uid/shoots"
        val registration = shootsCol(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(TrackerShoot::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
                trySend(list)
            }
        awaitClose { registration.remove() }
    }.distinctUntilChanged()

    fun observePayments(uid: String): Flow<List<TrackerPayment>> = callbackFlow {
        val path = "users/$uid/payments"
        val registration = paymentsCol(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(TrackerPayment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
                trySend(list)
            }
        awaitClose { registration.remove() }
    }.distinctUntilChanged()

    fun observePrivacyLockSettings(uid: String): Flow<PrivacyLockSettings> = callbackFlow {
        val path = "users/$uid/settings/privacy_lock"
        val registration = privacyLockDoc(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, path)
                    close(error)
                    return@addSnapshotListener
                }
                val parsed = if (snapshot != null && snapshot.exists()) {
                    snapshot.toObject(PrivacyLockSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: PrivacyLockSettings(id = "privacy_lock", userId = uid)
                } else {
                    PrivacyLockSettings(id = "privacy_lock", userId = uid)
                }
                trySend(parsed)
            }
        awaitClose { registration.remove() }
    }.distinctUntilChanged()

    suspend fun saveProject(uid: String, project: TrackerProject) {
        val isCreate = project.id.isBlank()
        val docRef = if (isCreate) projectsCol(uid).document() else projectsCol(uid).document(project.id)
        val path = "users/$uid/projects/${docRef.id}"
        val stage = project.stageEnum().name
        val normalizedHistory = project.history
            .takeLast(100)
            .map { entry ->
                val map = mutableMapOf<String, Any>(
                    "timestamp" to entry.timestamp.take(60),
                    "action" to entry.action.take(200),
                    "note" to entry.note.take(400)
                )
                if (entry.eventAt.isNotBlank()) map["eventAt"] = entry.eventAt.take(40)
                if (entry.fromStage.isNotBlank()) map["fromStage"] = entry.fromStage.take(40)
                if (entry.toStage.isNotBlank()) map["toStage"] = entry.toStage.take(40)
                map
            }

        try {
            if (isCreate) {
                val initialHistory = if (normalizedHistory.isEmpty()) {
                    listOf(
                        mapOf(
                            "timestamp" to FormatUtils.nowLogTimestamp(),
                            "action" to "Project banaya gaya (${project.stageEnum().label})",
                            "note" to ""
                        )
                    )
                } else {
                    normalizedHistory
                }
                val payload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "client" to project.client.trim().take(160),
                    "projectName" to project.projectName.trim().take(200),
                    "quantity" to project.quantity.coerceIn(1, 10000),
                    "amount" to max(0.0, FormatUtils.roundMoney(project.amount)),
                    "editDate" to project.editDate.trim().ifBlank { FormatUtils.todayIso() }.take(40),
                    "editedDate" to project.editedDate.trim().take(40),
                    "editedAt" to project.editedAt.trim().take(40),
                    "sentToClientAt" to project.sentToClientAt.trim().take(40),
                    "changesRequestedAt" to project.changesRequestedAt.trim().take(40),
                    "changesDoneAt" to project.changesDoneAt.trim().take(40),
                    "closedAt" to project.closedAt.trim().take(40),
                    "driveNumber" to project.driveNumber.trim().take(120),
                    "notes" to project.notes.trim().take(2000),
                    "status" to stage,
                    "history" to initialHistory,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "client" to project.client.trim().take(160),
                    "projectName" to project.projectName.trim().take(200),
                    "quantity" to project.quantity.coerceIn(1, 10000),
                    "amount" to max(0.0, FormatUtils.roundMoney(project.amount)),
                    "editDate" to project.editDate.trim().ifBlank { FormatUtils.todayIso() }.take(40),
                    "editedDate" to project.editedDate.trim().take(40),
                    "editedAt" to project.editedAt.trim().take(40),
                    "sentToClientAt" to project.sentToClientAt.trim().take(40),
                    "changesRequestedAt" to project.changesRequestedAt.trim().take(40),
                    "changesDoneAt" to project.changesDoneAt.trim().take(40),
                    "closedAt" to project.closedAt.trim().take(40),
                    "driveNumber" to project.driveNumber.trim().take(120),
                    "notes" to project.notes.trim().take(2000),
                    "status" to stage,
                    "history" to normalizedHistory,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                // Preserve existing legacy workType if already present on the record
                if (project.workType.isNotBlank()) {
                    updates["workType"] = project.workType.trim().take(120)
                }
                docRef.update(updates).await()
            }
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (isCreate) OperationType.CREATE else OperationType.UPDATE,
                path
            )
            throw e
        }
    }

    suspend fun deleteProject(uid: String, projectId: String) {
        val path = "users/$uid/projects/$projectId"
        try {
            projectsCol(uid).document(projectId).delete().await()
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            throw e
        }
    }

    suspend fun saveShoot(uid: String, shoot: TrackerShoot) {
        val isCreate = shoot.id.isBlank()
        val docRef = if (isCreate) shootsCol(uid).document() else shootsCol(uid).document(shoot.id)
        val path = "users/$uid/shoots/${docRef.id}"

        try {
            if (isCreate) {
                val payload = mapOf<String, Any>(
                    "userId" to uid,
                    "client" to shoot.client.trim().take(160),
                    "functionName" to shoot.functionName.trim().take(160),
                    "shootDate" to shoot.shootDate.trim().ifBlank { FormatUtils.todayIso() }.take(40),
                    "amount" to max(0.0, FormatUtils.roundMoney(shoot.amount)),
                    "duration" to shoot.durationEnum().name,
                    "style" to shoot.styleEnum().name,
                    "venue" to shoot.venue.trim().take(200),
                    "notes" to shoot.notes.trim().take(2000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val updates = mapOf<String, Any>(
                    "client" to shoot.client.trim().take(160),
                    "functionName" to shoot.functionName.trim().take(160),
                    "shootDate" to shoot.shootDate.trim().ifBlank { FormatUtils.todayIso() }.take(40),
                    "amount" to max(0.0, FormatUtils.roundMoney(shoot.amount)),
                    "duration" to shoot.durationEnum().name,
                    "style" to shoot.styleEnum().name,
                    "venue" to shoot.venue.trim().take(200),
                    "notes" to shoot.notes.trim().take(2000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
            }
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (isCreate) OperationType.CREATE else OperationType.UPDATE,
                path
            )
            throw e
        }
    }

    suspend fun deleteShoot(uid: String, shootId: String) {
        val path = "users/$uid/shoots/$shootId"
        try {
            shootsCol(uid).document(shootId).delete().await()
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            throw e
        }
    }

    suspend fun savePayment(uid: String, payment: TrackerPayment) {
        val isCreate = payment.id.isBlank()
        val docRef = if (isCreate) paymentsCol(uid).document() else paymentsCol(uid).document(payment.id)
        val path = "users/$uid/payments/${docRef.id}"
        val positiveAmount = max(0.01, FormatUtils.roundMoney(payment.amount))
        val category = payment.categoryEnum().name

        try {
            if (isCreate) {
                val payload = mapOf<String, Any>(
                    "userId" to uid,
                    "amount" to positiveAmount,
                    "date" to payment.date.trim().ifBlank { FormatUtils.todayIso() }.take(40),
                    "note" to payment.note.trim().take(1000),
                    "category" to category,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val updates = mapOf<String, Any>(
                    "amount" to positiveAmount,
                    "date" to payment.date.trim().ifBlank { FormatUtils.todayIso() }.take(40),
                    "note" to payment.note.trim().take(1000),
                    "category" to category,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
            }
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (isCreate) OperationType.CREATE else OperationType.UPDATE,
                path
            )
            throw e
        }
    }

    suspend fun deletePayment(uid: String, paymentId: String) {
        val path = "users/$uid/payments/$paymentId"
        try {
            paymentsCol(uid).document(paymentId).delete().await()
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            throw e
        }
    }

    suspend fun savePrivacyLockSettings(
        uid: String,
        pinHash: String,
        biometricEnabled: Boolean,
        autoLockSeconds: Int,
        alreadyExists: Boolean? = null
    ) {
        val docRef = privacyLockDoc(uid)
        val path = "users/$uid/settings/privacy_lock"
        val clampedSeconds = autoLockSeconds.coerceIn(10, 3600)
        val createPayload = mapOf<String, Any>(
            "userId" to uid,
            "pinHash" to pinHash.take(128),
            "biometricEnabled" to biometricEnabled,
            "autoLockSeconds" to clampedSeconds,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val updatePayload = mapOf<String, Any>(
            "pinHash" to pinHash.take(128),
            "biometricEnabled" to biometricEnabled,
            "autoLockSeconds" to clampedSeconds,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            when (alreadyExists) {
                true -> {
                    try {
                        docRef.update(updatePayload).await()
                    } catch (e: FirebaseFirestoreException) {
                        if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                            docRef.set(createPayload).await()
                        } else {
                            throw e
                        }
                    }
                }
                false -> docRef.set(createPayload).await()
                null -> {
                    val existing = docRef.get().await()
                    if (!existing.exists()) {
                        docRef.set(createPayload).await()
                    } else {
                        docRef.update(updatePayload).await()
                    }
                }
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            throw e
        }
    }

    suspend fun buildBackupJsonAsync(
        projects: List<TrackerProject>,
        shoots: List<TrackerShoot>,
        payments: List<TrackerPayment>
    ): String = withContext(Dispatchers.Default) {
        buildBackupJson(projects, shoots, payments)
    }

    fun buildBackupJson(
        projects: List<TrackerProject>,
        shoots: List<TrackerShoot>,
        payments: List<TrackerPayment>
    ): String {
        val root = JSONObject()
        root.put("app", "SAMYGRAPHER")
        root.put("version", 2)
        root.put("exportedAt", FormatUtils.todayIso())

        val projectsArr = JSONArray()
        projects.forEach { p ->
            val obj = JSONObject()
            obj.put("client", p.client)
            obj.put("projectName", p.projectName)
            obj.put("quantity", p.quantity)
            obj.put("amount", p.amount)
            obj.put("editDate", p.editDate)
            obj.put("editedDate", p.editedDate)
            obj.put("editedAt", p.editedAt)
            obj.put("sentToClientAt", p.sentToClientAt)
            obj.put("changesRequestedAt", p.changesRequestedAt)
            obj.put("changesDoneAt", p.changesDoneAt)
            obj.put("closedAt", p.closedAt)
            obj.put("driveNumber", p.driveNumber)
            obj.put("notes", p.notes)
            obj.put("status", p.stageEnum().name)
            val histArr = JSONArray()
            p.history.forEach { h ->
                val hObj = JSONObject()
                hObj.put("timestamp", h.timestamp)
                hObj.put("action", h.action)
                hObj.put("note", h.note)
                if (h.eventAt.isNotBlank()) hObj.put("eventAt", h.eventAt)
                if (h.fromStage.isNotBlank()) hObj.put("fromStage", h.fromStage)
                if (h.toStage.isNotBlank()) hObj.put("toStage", h.toStage)
                histArr.put(hObj)
            }
            obj.put("history", histArr)
            projectsArr.put(obj)
        }
        root.put("projects", projectsArr)

        val shootsArr = JSONArray()
        shoots.forEach { s ->
            val obj = JSONObject()
            obj.put("client", s.client)
            obj.put("functionName", s.functionName)
            obj.put("shootDate", s.shootDate)
            obj.put("amount", s.amount)
            obj.put("duration", s.durationEnum().name)
            obj.put("style", s.styleEnum().name)
            obj.put("venue", s.venue)
            obj.put("notes", s.notes)
            shootsArr.put(obj)
        }
        root.put("shoots", shootsArr)

        val paymentsArr = JSONArray()
        payments.forEach { pay ->
            val obj = JSONObject()
            obj.put("amount", pay.amount)
            obj.put("date", pay.date)
            obj.put("note", pay.note)
            obj.put("category", pay.categoryEnum().name)
            paymentsArr.put(obj)
        }
        root.put("payments", paymentsArr)

        return root.toString(2)
    }

    suspend fun restoreBackupJson(
        uid: String,
        rawJson: String,
        replaceExisting: Boolean
    ): BackupRestoreSummary {
        val parsed = withContext(Dispatchers.Default) {
            val root = JSONObject(rawJson.trim())
            val projectsArr = root.optJSONArray("projects") ?: JSONArray()
            val shootsArr = root.optJSONArray("shoots") ?: JSONArray()
            val paymentsArr = root.optJSONArray("payments") ?: JSONArray()

            if (projectsArr.length() == 0 && shootsArr.length() == 0 && paymentsArr.length() == 0) {
                throw IllegalArgumentException("Backup JSON mein koi projects, shoots ya payments nahi mile.")
            }
            Triple(projectsArr, shootsArr, paymentsArr)
        }
        val (projectsArr, shootsArr, paymentsArr) = parsed

        val operations = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>?>>()

        if (replaceExisting) {
            coroutineScope {
                val existingProjectsDeferred = async { projectsCol(uid).get().await() }
                val existingShootsDeferred = async { shootsCol(uid).get().await() }
                val existingPaymentsDeferred = async { paymentsCol(uid).get().await() }
                existingProjectsDeferred.await().documents.forEach { operations.add(it.reference to null) }
                existingShootsDeferred.await().documents.forEach { operations.add(it.reference to null) }
                existingPaymentsDeferred.await().documents.forEach { operations.add(it.reference to null) }
            }
        }

        var projectsCount = 0
        for (i in 0 until projectsArr.length()) {
            val item = projectsArr.optJSONObject(i) ?: continue
            val client = item.firstNonBlank("client", "clientName").ifBlank { "Unknown Client" }.take(160)
            val projectName = item.firstNonBlank("projectName", "name", "videoName", "title")
                .ifBlank { "Untitled Project" }.take(200)
            val quantity = item.optInt("quantity", item.optInt("qty", 1)).coerceIn(1, 10000)
            val amount = max(0.0, FormatUtils.roundMoney(item.optDouble("amount", item.optDouble("price", 0.0))))
            val editDate = item.firstNonBlank("editDate", "date").ifBlank { FormatUtils.todayIso() }.take(40)
            val editedAt = item.firstNonBlank("editedAt", "edited_at").take(40)
            val editedDate = item.firstNonBlank("editedDate", "edited_date", "completedDate")
                .ifBlank { if (editedAt.isNotBlank()) FormatUtils.extractDatePart(editedAt) else "" }
                .take(40)
            val sentToClientAt = item.firstNonBlank("sentToClientAt", "sent_to_client_at").take(40)
            val changesRequestedAt = item.firstNonBlank("changesRequestedAt", "changes_requested_at").take(40)
            val changesDoneAt = item.firstNonBlank("changesDoneAt", "changes_done_at").take(40)
            val closedAt = item.firstNonBlank("closedAt", "closed_at").take(40)
            val driveNumber = item.firstNonBlank("driveNumber", "drive", "hdd").take(120)
            val notes = item.firstNonBlank("notes", "note", "detail").take(2000)
            val stage = ProjectStage.fromRaw(item.firstNonBlank("status", "stage")).name

            val histList = mutableListOf<Map<String, Any>>()
            val histArr = item.optJSONArray("history") ?: item.optJSONArray("logs")
            if (histArr != null) {
                for (hIdx in 0 until minOf(histArr.length(), 100)) {
                    val hObj = histArr.optJSONObject(hIdx)
                    if (hObj != null) {
                        val hMap = mutableMapOf<String, Any>(
                            "timestamp" to hObj.firstNonBlank("timestamp", "time", "date").take(60),
                            "action" to hObj.firstNonBlank("action", "text", "label", "status").take(200),
                            "note" to hObj.firstNonBlank("note").take(400)
                        )
                        val eventAt = hObj.firstNonBlank("eventAt", "event_at").take(40)
                        val fromStage = hObj.firstNonBlank("fromStage", "from_stage").take(40)
                        val toStage = hObj.firstNonBlank("toStage", "to_stage").take(40)
                        if (eventAt.isNotBlank()) hMap["eventAt"] = eventAt
                        if (fromStage.isNotBlank()) hMap["fromStage"] = fromStage
                        if (toStage.isNotBlank()) hMap["toStage"] = toStage
                        histList.add(hMap)
                    } else {
                        val rawLine = histArr.optString(hIdx, "").trim()
                        if (rawLine.isNotEmpty()) {
                            histList.add(
                                mapOf(
                                    "timestamp" to "",
                                    "action" to rawLine.take(200),
                                    "note" to ""
                                )
                            )
                        }
                    }
                }
            }

            val payload = mapOf<String, Any>(
                "userId" to uid,
                "client" to client,
                "projectName" to projectName,
                "quantity" to quantity,
                "amount" to amount,
                "editDate" to editDate,
                "editedDate" to editedDate,
                "editedAt" to editedAt,
                "sentToClientAt" to sentToClientAt,
                "changesRequestedAt" to changesRequestedAt,
                "changesDoneAt" to changesDoneAt,
                "closedAt" to closedAt,
                "driveNumber" to driveNumber,
                "notes" to notes,
                "status" to stage,
                "history" to histList,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            operations.add(projectsCol(uid).document() to payload)
            projectsCount++
        }

        var shootsCount = 0
        for (i in 0 until shootsArr.length()) {
            val item = shootsArr.optJSONObject(i) ?: continue
            val client = item.firstNonBlank("client", "clientName").ifBlank { "Unknown Client" }.take(160)
            val functionName = item.firstNonBlank("functionName", "function", "event").ifBlank { "Wedding Shoot" }.take(160)
            val shootDate = item.firstNonBlank("shootDate", "date").ifBlank { FormatUtils.todayIso() }.take(40)
            val amount = max(0.0, FormatUtils.roundMoney(item.optDouble("amount", item.optDouble("price", 0.0))))
            val duration = ShootDuration.fromRaw(item.firstNonBlank("duration", "dayType")).name
            val style = ShootStyle.fromRaw(item.firstNonBlank("style", "shootType")).name
            val venue = item.firstNonBlank("venue", "location").take(200)
            val notes = item.firstNonBlank("notes", "detail", "note").take(2000)

            val payload = mapOf<String, Any>(
                "userId" to uid,
                "client" to client,
                "functionName" to functionName,
                "shootDate" to shootDate,
                "amount" to amount,
                "duration" to duration,
                "style" to style,
                "venue" to venue,
                "notes" to notes,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            operations.add(shootsCol(uid).document() to payload)
            shootsCount++
        }

        var paymentsCount = 0
        for (i in 0 until paymentsArr.length()) {
            val item = paymentsArr.optJSONObject(i) ?: continue
            val rawAmount = FormatUtils.roundMoney(item.optDouble("amount", 0.0))
            if (rawAmount <= 0.0) continue
            val date = item.firstNonBlank("date", "paymentDate").ifBlank { FormatUtils.todayIso() }.take(40)
            val note = item.firstNonBlank("note", "notes", "remark").take(1000)
            val category = PaymentCategory.fromRaw(item.firstNonBlank("category", "type")).name

            val payload = mapOf<String, Any>(
                "userId" to uid,
                "amount" to rawAmount,
                "date" to date,
                "note" to note,
                "category" to category,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            operations.add(paymentsCol(uid).document() to payload)
            paymentsCount++
        }

        try {
            operations.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (ref, data) ->
                    if (data == null) batch.delete(ref) else batch.set(ref, data)
                }
                batch.commit().await()
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            throw e
        }

        return BackupRestoreSummary(
            projectsRestored = projectsCount,
            shootsRestored = shootsCount,
            paymentsRestored = paymentsCount
        )
    }

    /**
     * Permanently deletes ONLY the authenticated user's SAMYGRAPHER work records:
     * - users/{uid}/projects (includes workflow history, editing dates, and status history)
     * - users/{uid}/shoots
     * - users/{uid}/payments
     *
     * NEVER touches:
     * - Firebase Auth account / Google Sign-In
     * - users/{uid} profile document
     * - users/{uid}/settings/privacy_lock (Security PIN hash & biometric config)
     * - Other users' data
     *
     * Captures exact server snapshots (Source.SERVER) before mutating, then deletes via
     * atomic Firestore server transactions (single transaction for <= 500 docs, or chunked
     * transactions with automatic compensating rollback for > 500 docs) to prevent partial deletion.
     */
    suspend fun wipeAllUserData(uid: String): WipeDataSummary {
        require(uid.isNotBlank()) { "Authentication required to wipe data." }
        try {
            val (projectDocs, shootDocs, paymentDocs) = coroutineScope {
                val projectsDeferred = async {
                    projectsCol(uid).get(Source.SERVER).await().documents.map { doc ->
                        CapturedWipeDoc(doc.reference, doc.reference.path, doc.data.orEmpty())
                    }
                }
                val shootsDeferred = async {
                    shootsCol(uid).get(Source.SERVER).await().documents.map { doc ->
                        CapturedWipeDoc(doc.reference, doc.reference.path, doc.data.orEmpty())
                    }
                }
                val paymentsDeferred = async {
                    paymentsCol(uid).get(Source.SERVER).await().documents.map { doc ->
                        CapturedWipeDoc(doc.reference, doc.reference.path, doc.data.orEmpty())
                    }
                }
                Triple(projectsDeferred.await(), shootsDeferred.await(), paymentsDeferred.await())
            }

            val allDocs = ArrayList<CapturedWipeDoc<com.google.firebase.firestore.DocumentReference>>(
                projectDocs.size + shootDocs.size + paymentDocs.size
            ).apply {
                addAll(projectDocs)
                addAll(shootDocs)
                addAll(paymentDocs)
            }

            val profileRef = userDoc(uid)
            val backend = object : WipeTransactionBackend<com.google.firebase.firestore.DocumentReference> {
                override suspend fun deleteAtomically(
                    docs: List<CapturedWipeDoc<com.google.firebase.firestore.DocumentReference>>
                ) {
                    db.runTransaction { tx ->
                        // Server read guarantees online transactional commit & ownership check before writes
                        tx.get(profileRef)
                        docs.forEach { tx.delete(it.ref) }
                        null
                    }.await()
                }

                override suspend fun restoreAtomically(
                    docs: List<CapturedWipeDoc<com.google.firebase.firestore.DocumentReference>>
                ) {
                    db.runTransaction { tx ->
                        tx.get(profileRef)
                        docs.forEach { tx.set(it.ref, it.data) }
                        null
                    }.await()
                }
            }

            TransactionalWipeExecutor.execute(
                uid = uid,
                docs = allDocs,
                backend = backend
            )

            return WipeDataSummary(
                projectsDeleted = projectDocs.size,
                shootsDeleted = shootDocs.size,
                paymentsDeleted = paymentDocs.size
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            throw e
        }
    }

    private fun JSONObject.firstNonBlank(vararg keys: String): String {
        for (key in keys) {
            val value = optString(key, "").trim()
            if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                return value
            }
        }
        return ""
    }
}
