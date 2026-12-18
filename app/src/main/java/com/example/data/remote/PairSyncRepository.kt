package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.DeviceNode
import com.example.data.model.PairingSession
import com.example.data.model.SyncRequest
import com.example.data.model.SyncRequestType
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date

class PairSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before syncing.")
    }

    fun observeUserSessions(userId: String): Flow<List<PairingSession>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "pairing_sessions"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PairingSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSyncRequests(sessionId: String, userId: String): Flow<List<SyncRequest>> = flow {
        require(sessionId.isNotBlank() && userId.isNotBlank()) {
            "Session ID and User ID must not be blank"
        }
        val path = "pairing_sessions/$sessionId/sync_requests"
        emitAll(
            db.collection("pairing_sessions")
                .document(sessionId)
                .collection("sync_requests")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDeviceNodes(userId: String): Flow<List<DeviceNode>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/device_nodes"
        emitAll(
            db.collection("users")
                .document(userId)
                .collection("device_nodes")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DeviceNode::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun registerDeviceNode(
        deviceId: String,
        deviceName: String,
        lastPairedCode: String? = null
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/device_nodes/$deviceId"
        return try {
            val uid = requireUserId()
            val safeId = deviceId.trim().take(64)
            val safeName = deviceName.trim().take(60).ifBlank { "Android Terminal" }
            val safeCode = lastPairedCode?.trim()?.take(12)?.takeIf { it.isNotEmpty() }
            require(safeId.length >= 8) { "Device UUID is invalid" }

            val docRef = db.collection("users").document(uid)
                .collection("device_nodes").document(safeId)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (!existing.exists()) {
                val createPayload = mapOf(
                    "deviceId" to safeId,
                    "deviceName" to safeName,
                    "lastPairedCode" to safeCode,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mapOf(
                    "deviceName" to safeName,
                    "lastPairedCode" to safeCode,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createPairingSession(
        deviceId: String,
        deviceName: String
    ): Result<PairingSession> {
        var docPath = "pairing_sessions"
        return try {
            val uid = requireUserId()
            val safeDeviceId = deviceId.trim().take(64)
            val safeDeviceName = deviceName.trim().take(60).ifBlank { "Android Terminal" }
            require(safeDeviceId.length >= 8) { "Device UUID must be initialized" }

            var chosenCode = ""
            for (attempt in 0 until 6) {
                val candidate = (100000..999999).random().toString()
                val checkRef = db.collection("pairing_sessions").document(candidate)
                val snap = checkRef.get().await()
                if (!snap.exists()) {
                    chosenCode = candidate
                    break
                }
            }
            require(chosenCode.isNotBlank()) { "Unable to allocate a unique sync code. Try again." }

            val docRef = db.collection("pairing_sessions").document(chosenCode)
            docPath = docRef.path
            val expiresAt = Timestamp(Date(System.currentTimeMillis() + SESSION_TTL_MILLIS))

            val payload = mapOf(
                "syncCode" to chosenCode,
                "hostUid" to uid,
                "hostDeviceId" to safeDeviceId,
                "hostDeviceName" to safeDeviceName,
                "memberUids" to listOf(uid),
                "status" to "waiting",
                "expiresAt" to expiresAt,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()

            val created = PairingSession(
                id = chosenCode,
                syncCode = chosenCode,
                hostUid = uid,
                hostDeviceId = safeDeviceId,
                hostDeviceName = safeDeviceName,
                memberUids = listOf(uid),
                status = "waiting",
                expiresAt = expiresAt,
                createdAt = Timestamp.now(),
                updatedAt = Timestamp.now()
            )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinPairingSession(
        rawCodeOrQr: String,
        peerDeviceId: String,
        peerDeviceName: String
    ): Result<PairingSession> {
        val code = parseSyncCode(rawCodeOrQr)
        var docPath = "pairing_sessions/$code"
        return try {
            val uid = requireUserId()
            require(code.length in 4..12) { "Enter a valid 4–12 character sync code." }
            val safePeerId = peerDeviceId.trim().take(64)
            val safePeerName = peerDeviceName.trim().take(60).ifBlank { "Android Peer" }
            require(safePeerId.length >= 8) { "Device UUID is not ready yet." }

            val docRef = db.collection("pairing_sessions").document(code)
            docPath = docRef.path
            val snap = docRef.get().await()
            if (!snap.exists()) {
                return Result.failure(IllegalArgumentException("No active pairing session found for code $code."))
            }

            val session = snap.toObject(
                PairingSession::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalStateException("Invalid pairing session data."))

            if (session.status == "closed") {
                return Result.failure(IllegalStateException("This pairing session has already been closed."))
            }
            val now = Timestamp.now()
            if (session.status == "waiting" && session.expiresAt != null && session.expiresAt.seconds < now.seconds) {
                return Result.failure(IllegalStateException("Sync code $code has expired. Generate a fresh code."))
            }
            if (session.status == "paired") {
                if (uid in session.memberUids) {
                    return Result.success(session)
                }
                return Result.failure(IllegalStateException("Session $code is already paired with another device."))
            }

            val updatedMembers = if (uid in session.memberUids) {
                session.memberUids
            } else {
                (session.memberUids + uid).distinct()
            }

            val updateMap = mutableMapOf<String, Any>(
                "peerDeviceId" to safePeerId,
                "peerDeviceName" to safePeerName,
                "status" to "paired",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (uid !in session.memberUids) {
                updateMap["memberUids"] = updatedMembers
            }

            docRef.update(updateMap).await()
            Result.success(
                session.copy(
                    peerDeviceId = safePeerId,
                    peerDeviceName = safePeerName,
                    memberUids = updatedMembers,
                    status = "paired"
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun closePairingSession(sessionId: String): Result<Unit> {
        val docPath = "pairing_sessions/$sessionId"
        return try {
            requireUserId()
            require(sessionId.isNotBlank()) { "Session ID is required" }
            db.collection("pairing_sessions").document(sessionId)
                .update(
                    mapOf(
                        "status" to "closed",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun sendSyncRequest(
        sessionId: String,
        senderDeviceId: String,
        senderDeviceName: String,
        requestType: SyncRequestType,
        title: String,
        payload: String
    ): Result<Unit> {
        var docPath = "pairing_sessions/$sessionId/sync_requests"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().take(100)
            val safePayload = payload.trim().take(1000)
            val safeDeviceId = senderDeviceId.trim().take(64)
            val safeDeviceName = senderDeviceName.trim().take(60).ifBlank { "Android Terminal" }

            require(sessionId.isNotBlank()) { "Select or pair a session first." }
            require(safeTitle.isNotEmpty()) { "Request title cannot be empty." }
            require(safeDeviceId.length >= 8) { "Device UUID is invalid." }

            // Fetch live session document so memberUids matches security rules 1:1
            val sessionSnap = db.collection("pairing_sessions").document(sessionId).get().await()
            val liveSession = sessionSnap.toObject(PairingSession::class.java)
                ?: return Result.failure(IllegalStateException("Pairing session not found."))
            if (liveSession.status == "closed") {
                return Result.failure(IllegalStateException("Session is closed. Start a new pairing session."))
            }

            val reqRef = db.collection("pairing_sessions")
                .document(sessionId)
                .collection("sync_requests")
                .document()
            docPath = reqRef.path

            val reqPayload = mapOf(
                "sessionId" to sessionId,
                "senderUid" to uid,
                "senderDeviceId" to safeDeviceId,
                "senderDeviceName" to safeDeviceName,
                "memberUids" to liveSession.memberUids,
                "requestType" to requestType.name,
                "title" to safeTitle,
                "payload" to safePayload,
                "status" to "pending",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            reqRef.set(reqPayload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun respondToSyncRequest(
        sessionId: String,
        requestId: String,
        accept: Boolean,
        responderDeviceId: String,
        note: String? = null
    ): Result<Unit> {
        val docPath = "pairing_sessions/$sessionId/sync_requests/$requestId"
        return try {
            requireUserId()
            require(sessionId.isNotBlank() && requestId.isNotBlank()) { "Invalid request reference" }
            val safeResponderId = responderDeviceId.trim().take(64)
            require(safeResponderId.length >= 8) { "Invalid responder Device UUID" }
            val safeNote = note?.trim()?.take(200)?.takeIf { it.isNotEmpty() }

            val updatePayload = mapOf(
                "status" to if (accept) "accepted" else "rejected",
                "respondedByDeviceId" to safeResponderId,
                "responseNote" to safeNote,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("pairing_sessions")
                .document(sessionId)
                .collection("sync_requests")
                .document(requestId)
                .update(updatePayload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private const val SESSION_TTL_MILLIS = 15 * 60 * 1000L

        fun parseSyncCode(raw: String): String {
            val trimmed = raw.trim()
            val uriPrefix = "pairsync://join/"
            val extracted = if (trimmed.startsWith(uriPrefix, ignoreCase = true)) {
                trimmed.drop(uriPrefix.length).substringBefore("?")
            } else {
                trimmed
            }
            return extracted.replace(Regex("[^a-zA-Z0-9_\\-]"), "").take(12)
        }
    }
}
