package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.DeviceIdentityStore
import com.example.data.model.DeviceIdentity
import com.example.data.model.DeviceNode
import com.example.data.model.PairingSession
import com.example.data.model.SyncRequest
import com.example.data.model.SyncRequestType
import com.example.data.model.UiState
import com.example.data.remote.PairSyncRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PairSyncViewModel(
    private val repository: PairSyncRepository,
    private val identityStore: DeviceIdentityStore,
    private val currentUserId: String
) : ViewModel() {

    val deviceIdentity: StateFlow<DeviceIdentity> = identityStore.identityFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = DeviceIdentity()
        )

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    val sessionsState: StateFlow<UiState<List<PairingSession>>> =
        repository.observeUserSessions(currentUserId)
            .map<List<PairingSession>, UiState<List<PairingSession>>> { sessions ->
                if (_selectedSessionId.value == null && sessions.isNotEmpty()) {
                    val preferred = sessions.firstOrNull { it.status == "paired" }
                        ?: sessions.firstOrNull { it.status == "waiting" }
                        ?: sessions.first()
                    _selectedSessionId.value = preferred.id
                }
                UiState.Success(sessions)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing sessions", root)
                emit(UiState.Error(root.message ?: "Failed to observe pairing sessions"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val activeSession: StateFlow<PairingSession?> =
        combine(sessionsState, _selectedSessionId) { state, selectedId ->
            val list = (state as? UiState.Success)?.data ?: return@combine null
            list.firstOrNull { it.id == selectedId }
                ?: list.firstOrNull { it.status != "closed" }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null
        )

    val syncRequestsState: StateFlow<UiState<List<SyncRequest>>> =
        activeSession
            .flatMapLatest { session ->
                val sid = session?.id
                if (sid.isNullOrBlank()) {
                    flowOf<UiState<List<SyncRequest>>>(UiState.Success(emptyList()))
                } else {
                    repository.observeSyncRequests(sid, currentUserId)
                        .map<List<SyncRequest>, UiState<List<SyncRequest>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Error observing sync requests", root)
                            emit(UiState.Error(root.message ?: "Failed to load sync requests"))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Success(emptyList())
            )

    val deviceNodesState: StateFlow<UiState<List<DeviceNode>>> =
        repository.observeDeviceNodes(currentUserId)
            .map<List<DeviceNode>, UiState<List<DeviceNode>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing device nodes", root)
                emit(UiState.Error(root.message ?: "Failed to load device nodes"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    init {
        viewModelScope.launch {
            val identity = identityStore.ensureDeviceIdentity()
            repository.registerDeviceNode(identity.deviceId, identity.deviceName)
        }
    }

    fun selectSession(sessionId: String) {
        _selectedSessionId.value = sessionId
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun createPairingSession(onCreated: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            val identity = identityStore.ensureDeviceIdentity()
            repository.createPairingSession(identity.deviceId, identity.deviceName)
                .onSuccess { created ->
                    _selectedSessionId.value = created.syncCode
                    repository.registerDeviceNode(identity.deviceId, identity.deviceName, created.syncCode)
                    _statusBanner.value = "Sync code ${created.syncCode} ready. Scan QR or enter code on peer device."
                    onCreated()
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Failed to create pairing session."
                }
            _isBusy.value = false
        }
    }

    fun joinPairingSession(rawCodeOrQr: String, onPaired: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            val identity = identityStore.ensureDeviceIdentity()
            repository.joinPairingSession(rawCodeOrQr, identity.deviceId, identity.deviceName)
                .onSuccess { paired ->
                    _selectedSessionId.value = paired.syncCode
                    repository.registerDeviceNode(identity.deviceId, identity.deviceName, paired.syncCode)
                    _statusBanner.value = "Paired with ${paired.hostDeviceName} (Session ${paired.syncCode})."
                    onPaired()
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Failed to pair with code."
                }
            _isBusy.value = false
        }
    }

    fun closeSession(sessionId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.closePairingSession(sessionId)
                .onSuccess {
                    _statusBanner.value = "Session $sessionId closed."
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Unable to close session."
                }
            _isBusy.value = false
        }
    }

    fun sendSyncRequest(
        requestType: SyncRequestType,
        title: String,
        payload: String,
        onSent: () -> Unit = {}
    ) {
        val session = activeSession.value ?: run {
            _statusBanner.value = "Pair or host a session before sending requests."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val identity = identityStore.ensureDeviceIdentity()
            repository.sendSyncRequest(
                sessionId = session.id,
                senderDeviceId = identity.deviceId,
                senderDeviceName = identity.deviceName,
                requestType = requestType,
                title = title,
                payload = payload
            ).onSuccess {
                _statusBanner.value = "Dispatched to session ${session.syncCode}."
                onSent()
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Failed to dispatch sync request."
            }
            _isBusy.value = false
        }
    }

    fun respondToRequest(request: SyncRequest, accept: Boolean, note: String? = null) {
        viewModelScope.launch {
            _isBusy.value = true
            val identity = identityStore.ensureDeviceIdentity()
            repository.respondToSyncRequest(
                sessionId = request.sessionId,
                requestId = request.id,
                accept = accept,
                responderDeviceId = identity.deviceId,
                note = note
            ).onSuccess {
                _statusBanner.value = if (accept) {
                    "Request \"${request.title}\" accepted & synced."
                } else {
                    "Request \"${request.title}\" declined."
                }
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Failed to respond to request."
            }
            _isBusy.value = false
        }
    }

    fun updateDeviceName(newName: String) {
        viewModelScope.launch {
            identityStore.updateDeviceName(newName)
            val updated = identityStore.ensureDeviceIdentity()
            repository.registerDeviceNode(updated.deviceId, updated.deviceName)
                .onSuccess {
                    _statusBanner.value = "Device alias updated to \"${updated.deviceName}\"."
                }
        }
    }

    fun regenerateAnonymousUuid() {
        viewModelScope.launch {
            _isBusy.value = true
            val updated = identityStore.regenerateDeviceId()
            repository.registerDeviceNode(updated.deviceId, updated.deviceName)
                .onSuccess {
                    _statusBanner.value = "Generated new anonymous UUID: ${updated.shortTag}…"
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Updated local UUID."
                }
            _isBusy.value = false
        }
    }

    private companion object {
        const val TAG = "PairSyncVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
