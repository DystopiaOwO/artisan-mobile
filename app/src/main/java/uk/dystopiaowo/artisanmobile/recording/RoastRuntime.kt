package uk.dystopiaowo.artisanmobile.recording

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executors
import uk.dystopiaowo.artisanmobile.RoastFinishCoordinator
import uk.dystopiaowo.artisanmobile.RoastFinishState
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.driver.ModbusDeviceRepository
import uk.dystopiaowo.artisanmobile.driver.ModbusPollingSession
import uk.dystopiaowo.artisanmobile.driver.ModbusSample
import uk.dystopiaowo.artisanmobile.driver.ModbusSampleListener
import uk.dystopiaowo.artisanmobile.persistence.SQLiteRoastJournalRepository
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastCompletionRetryState
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastEventStore
import uk.dystopiaowo.artisanmobile.roast.RoastEventTemperatureSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastEventType
import uk.dystopiaowo.artisanmobile.roast.RoastEventTypes
import uk.dystopiaowo.artisanmobile.roast.RoastPersistedSession
import uk.dystopiaowo.artisanmobile.roast.RoastSample
import uk.dystopiaowo.artisanmobile.roast.RoastSampleDebugSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSaveResult
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSample
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.transport.BluetoothClassicSppTransport
import uk.dystopiaowo.artisanmobile.transport.BluetoothSppTransportRegistry
import uk.dystopiaowo.artisanmobile.transport.SppConnectionSnapshot
import uk.dystopiaowo.artisanmobile.transport.SppConnectionState

/** Process-owned recording state. All state transitions are made on the main thread. */
internal class RoastRuntime private constructor(private val context: Context) {
    interface Listener {
        fun onSessionReplaced()
        fun onConnection(snapshot: SppConnectionSnapshot)
        fun onSample(sample: ModbusSample, device: BluetoothDeviceInfo)
        fun onEvents(events: List<RoastEvent>)
        fun onError(message: String)
        fun onPersistenceChanged(message: String?)
        fun onCompletionChanged(
            inProgress: Boolean,
            pending: Boolean,
            error: String?,
            completed: RoastPersistedSession?,
        )
    }

    val executor = Executors.newSingleThreadExecutor()
    val journal = SQLiteRoastJournalRepository(context)
    var session = RoastSession()
        private set
    var activeSessionContext: RoastPersistedSession? = null
    var runningProfile: DeviceProfile? = null
    var eventStore = RoastEventStore()
        set(value) {
            field = value
            listeners.toList().forEach { it.onEvents(value.snapshot()) }
        }
    var dryEndTemperature: Double? = null
    var startInProgress = false
    val completionRetryState = RoastCompletionRetryState()
    var device: BluetoothDeviceInfo? = null
        private set
    var transport: BluetoothClassicSppTransport? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<Listener>()
    private var profile: DeviceProfile? = null
    private var polling: ModbusPollingSession? = null
    private var removeTransportListener: (() -> Unit)? = null
    private var generation = 0
    private var reconnectEnabled = false
    private var latestSample: ModbusSample? = null
    private var continuity: RecordingContinuity? = null
    private var journalWrites: PendingJournalWrites? = null
    private var pendingWriteError: String? = null
    private var writeRetryPending = false
    private var completionInProgress = false
    private var completionError: String? = null
    private var completedSession: RoastPersistedSession? = null
    private var foregroundStarting = false
    private val foregroundCallbacks = mutableListOf<(String?) -> Unit>()
    private val reconnect: Runnable = Runnable {
        if (isRecording() && lifecycle.foregroundActive && reconnectEnabled) transport?.connect()
    }
    private val lifecycle = ForegroundRecordingLifecycle(
        connection = { transport?.snapshot()?.state },
        reconnectEnabled = { reconnectEnabled },
        startPolling = ::startPolling,
        stopPolling = ::stopPolling,
        scheduleReconnect = ::scheduleReconnect,
        cancelReconnect = { handler.removeCallbacks(reconnect) },
    )
    val startGuard = RoastStartGuard(
        sessionStatus = { session.snapshot().status },
        completionInProgress = { completionInProgress },
        completionPending = { completionRetryState.isPending },
        foregroundInUse = { lifecycle.foregroundActive || foregroundStarting },
        stopForeground = ::stopForeground,
    )
    val hasActiveRecording: Boolean
        get() = continuity != null && lifecycle.foregroundActive && lifecycle.recordingConfigured

    private val automaticEvents = AutomaticRoastEvents(
        sessionStatus = { session.snapshot().status },
        events = { eventStore.snapshot() },
        beanTemperatureChannelId = {
            activeSessionContext?.channels?.firstOrNull { it.semanticRole == RoastChannelSemanticRole.BT }?.channelId
        },
        dryEndTemperature = { dryEndTemperature },
        addEvent = { type, sample -> addEvent(type, null, sample.timestampMillis, temperatures(sample)) },
    )

    private val retryWrites = Runnable {
        val writes = journalWrites ?: return@Runnable
        executor.execute { publishWriteResult(writes, writes.flush()) }
    }

    fun addListener(listener: Listener): () -> Unit {
        listeners += listener
        listener.onEvents(eventStore.snapshot())
        listener.onPersistenceChanged(pendingWriteError)
        listener.onCompletionChanged(completionInProgress, completionRetryState.isPending, completionError, completedSession)
        transport?.snapshot()?.let(listener::onConnection)
        val currentDevice = device
        val sample = latestSample
        if (currentDevice != null && sample != null) listener.onSample(sample, currentDevice)
        return { listeners -= listener }
    }

    fun newSession(): RoastSession {
        startGuard.checkCanReplaceSession()
        return RoastSession().also {
            session = it
            listeners.toList().forEach(Listener::onSessionReplaced)
        }
    }

    fun ensureForeground(callback: (String?) -> Unit) {
        if (lifecycle.foregroundActive) {
            callback(null)
            return
        }
        foregroundCallbacks += callback
        if (foregroundStarting) return
        foregroundStarting = true
        try {
            context.startForegroundService(Intent(context, RoastForegroundService::class.java))
        } catch (error: RuntimeException) {
            foregroundStarted(error.message ?: error.javaClass.simpleName)
        }
    }

    fun foregroundStarted(error: String?) {
        foregroundStarting = false
        if (error == null) lifecycle.foregroundStarted() else lifecycle.foregroundStopped()
        val callbacks = foregroundCallbacks.toList()
        foregroundCallbacks.clear()
        callbacks.forEach { it(error) }
    }

    fun foregroundStopped() {
        if (isRecording()) {
            continuity?.interrupt(System.currentTimeMillis(), "烘焙前景服務已停止")
            lifecycle.foregroundStopped()
            if (!lifecycle.recordingConfigured) {
                stopPolling()
                handler.removeCallbacks(reconnect)
            }
            reportError("烘焙前景服務已停止，取樣已中斷；請重新開啟 App")
        } else {
            lifecycle.foregroundStopped()
        }
    }

    fun stopForeground() {
        context.stopService(Intent(context, RoastForegroundService::class.java))
    }

    fun beginRecording(persisted: RoastPersistedSession, recordingProfile: DeviceProfile, threshold: Double?) {
        activeSessionContext = persisted
        runningProfile = recordingProfile
        dryEndTemperature = threshold
        prepareJournal(persisted)
        val writes = requireNotNull(journalWrites)
        continuity = RecordingContinuity(
            session = session,
            channels = persisted.channels,
            pollingIntervalMs = recordingProfile.pollingIntervalMs,
            append = { sample, debug ->
                executor.execute { publishWriteResult(writes, writes.append(sample, debug)) }
            },
            log = { Log.w(TAG, "session=${persisted.sessionId} $it") },
            hasCharge = { eventStore.snapshot().any { it.type == RoastEventTypes.CHARGE } },
            hasDrop = { eventStore.snapshot().any { it.type.id == RoastEventTypes.DROP.id } },
            onCharge = automaticEvents::chargeDetected,
            onAcceptedSample = automaticEvents::sampleAccepted,
        )
        reconnectEnabled = device != null
        val currentTransport = transport
        if (currentTransport?.snapshot()?.state != SppConnectionState.CONNECTED) {
            continuity?.interrupt(System.currentTimeMillis(), currentTransport?.snapshot()?.lastError ?: "裝置未連線")
        }
        lifecycle.recordingStarted()
    }

    fun finishRecording() {
        continuity = null
        lifecycle.recordingFinished()
    }

    fun prepareJournal(persisted: RoastPersistedSession) {
        if (journalWrites?.sessionId != persisted.sessionId) {
            handler.removeCallbacks(retryWrites)
            pendingWriteError = null
            writeRetryPending = false
            journalWrites = PendingJournalWrites(journal, persisted.sessionId, persisted.snapshot.samples.size)
            listeners.toList().forEach { it.onPersistenceChanged(null) }
        }
    }

    fun bindDevice(selectedProfile: DeviceProfile, selectedDevice: BluetoothDeviceInfo) {
        val nextTransport = BluetoothSppTransportRegistry.getOrCreate(context, selectedProfile, selectedDevice)
        device = selectedDevice
        profile = selectedProfile
        if (transport === nextTransport) {
            onConnection(nextTransport.snapshot())
            return
        }
        if (isRecording()) reconnectEnabled = true
        stopPolling()
        removeTransportListener?.invoke()
        transport?.disconnect()
        transport = nextTransport
        latestSample = null
        removeTransportListener = nextTransport.addStateListener { snapshot ->
            handler.post {
                if (transport === nextTransport) onConnection(snapshot)
            }
        }
    }

    fun connect() {
        reconnectEnabled = true
        transport?.connect()
    }

    fun disconnect() {
        reconnectEnabled = false
        handler.removeCallbacks(reconnect)
        transport?.disconnect("使用者中斷連線")
    }

    fun reconnect() {
        reconnectEnabled = true
        transport?.reconnect()
    }

    fun resetDevice() {
        reconnectEnabled = false
        handler.removeCallbacks(reconnect)
        stopPolling()
        removeTransportListener?.invoke()
        removeTransportListener = null
        transport?.disconnect()
        transport = null
        device = null
        profile = null
        latestSample = null
    }

    fun addEvent(
        type: RoastEventType,
        note: String?,
        timestampMillis: Long,
        temperatureSnapshot: RoastEventTemperatureSnapshot? = latestTemperatureSnapshot(),
    ) {
        val snapshot = session.snapshot()
        if (snapshot.status != RoastSessionStatus.RUNNING) return
        val writes = requireNotNull(journalWrites) { "烘焙紀錄尚未準備好" }
        val event = eventStore.addEvent(
            session = snapshot,
            type = type,
            timestampMillis = timestampMillis,
            temperatureSnapshot = temperatureSnapshot,
            note = note,
        )
        listeners.toList().forEach { it.onEvents(eventStore.snapshot()) }
        executor.execute { publishWriteResult(writes, writes.upsert(event)) }
    }

    private fun temperatures(sample: RoastSessionSample?): RoastEventTemperatureSnapshot? {
        val values = sample?.readings?.filter { it.error == null && it.value != null }
            ?.associate { it.channelId to requireNotNull(it.value) }.orEmpty()
        return values.takeIf { it.isNotEmpty() }?.let(::RoastEventTemperatureSnapshot)
    }

    private fun latestTemperatureSnapshot() = temperatures(session.snapshot().latestSample)

    fun chargeDetectionMessage(): String {
        val events = eventStore.snapshot()
        if (events.any { it.type == RoastEventTypes.CHARGE }) return "已記錄入豆事件"
        if (events.any { it.type.id == RoastEventTypes.DROP.id }) return "已觸發出豆，自動入豆偵測已停止"
        val recorder = continuity?.takeIf { it.hasBeanTemperatureChannel }
            ?: return "BT 通道未設定，無法自動標記入豆"
        val high = recorder.chargeHighWatermark()?.let { "目前 BT 高點 ${String.format(Locale.US, "%.1f", it)}°C；" }.orEmpty()
        return "等待入豆：${high}BT 自高點下降 5°C，連續 2 筆確認"
    }

    private fun onConnection(snapshot: SppConnectionSnapshot) {
        listeners.toList().forEach { it.onConnection(snapshot) }
        when (snapshot.state) {
            SppConnectionState.CONNECTED -> {
                handler.removeCallbacks(reconnect)
                if (!isRecording() || lifecycle.foregroundActive) startPolling()
            }
            SppConnectionState.DISCONNECTED, SppConnectionState.ERROR -> {
                stopPolling()
                if (isRecording()) {
                    continuity?.interrupt(System.currentTimeMillis(), snapshot.lastError ?: "藍牙連線中斷")
                    scheduleReconnect()
                }
            }
            SppConnectionState.CONNECTING -> stopPolling()
        }
    }

    private fun startPolling() {
        if (polling != null) return
        val currentTransport = transport ?: return
        val currentProfile = if (isRecording()) runningProfile ?: profile else profile
        val currentDevice = device ?: return
        val repository = ModbusDeviceRepository(
            profile = currentProfile ?: return,
            transport = currentTransport,
            timeSource = { System.currentTimeMillis() },
        )
        val pollGeneration = ++generation
        polling = ModbusPollingSession(repository).also { poller ->
            poller.start(ModbusSampleListener { sample ->
                handler.post {
                    if (generation == pollGeneration) onSample(sample, currentDevice)
                }
            }, { error ->
                handler.post {
                    if (generation == pollGeneration) {
                        currentTransport.disconnect("輪詢失敗：${error.message ?: error.javaClass.simpleName}")
                    }
                }
            })
        }
    }

    private fun stopPolling() {
        generation++
        polling?.close()
        polling = null
    }

    private fun onSample(sample: ModbusSample, selectedDevice: BluetoothDeviceInfo) {
        latestSample = sample
        if (isRecording()) {
            continuity?.record(
                RoastSample(sample.timestampMillis, sample.readings.map {
                    RoastChannelReading(it.channelId, it.scaledValue, it.unit, it.error, it.rawValue)
                }),
                RoastSampleDebugSnapshot(
                    sample.debug.lastTxHex, sample.debug.lastRxHex, sample.debug.responseTimeMs,
                    sample.debug.crcValid, sample.debug.lastError,
                ),
            )
        }
        listeners.toList().forEach { it.onSample(sample, selectedDevice) }
        if (sample.readings.isNotEmpty() && sample.readings.all { it.error != null }) {
            transport?.disconnect(sample.readings.joinToString { "${it.channelId}: ${it.error}" })
        }
    }

    private fun scheduleReconnect() {
        handler.removeCallbacks(reconnect)
        if (isRecording() && lifecycle.foregroundActive && reconnectEnabled && transport != null) {
            handler.postDelayed(reconnect, RECONNECT_DELAY_MS)
        }
    }

    /** Called on the serial journal executor, after all earlier samples and events. */
    fun finishJournal(snapshot: RoastSessionSnapshot, events: List<RoastEvent>): RoastSessionSaveResult {
        val sessionId = requireNotNull(snapshot.sessionId)
        val writes = journalWrites
            ?: return RoastSessionSaveResult(sessionId, saved = false, errorMessage = "烘焙紀錄尚未準備好")
        if (writes.sessionId != sessionId) {
            return RoastSessionSaveResult(sessionId, saved = false, errorMessage = "烘焙紀錄與待保存樣本不一致")
        }
        val result = writes.finish(snapshot, events)
        publishWriteResult(writes, if (writes.hasPending) result else RoastSessionSaveResult(sessionId, saved = true))
        return result
    }

    /** Drop, pending writes, and completion share this runtime's serial journal executor. */
    fun finishRoast(timestampMillis: Long = System.currentTimeMillis()) {
        if (completionInProgress) return
        RoastFinishCoordinator(
            session = session,
            events = eventStore,
            repository = journal,
            retryState = completionRetryState,
            executeInBackground = { executor.execute(it) },
            executeOnMain = { task -> handler.post { task() } },
            writeDrop = { sessionId, event ->
                val writes = journalWrites
                if (writes == null || writes.sessionId != sessionId) {
                    RoastSessionSaveResult(sessionId, saved = false, errorMessage = "烘焙紀錄尚未準備好")
                } else {
                    val result = writes.writeDrop(event)
                    publishWriteResult(writes, if (writes.hasPending) result else RoastSessionSaveResult(sessionId, true))
                    result
                }
            },
            finishJournal = { _, snapshot, events -> finishJournal(snapshot, events) },
            onSessionStopped = ::finishRecording,
        ).finish(
            timestampMillis = timestampMillis,
            temperatureSnapshot = latestTemperatureSnapshot(),
            onEventsChanged = { events -> listeners.toList().forEach { it.onEvents(events) } },
            onStateChanged = { state ->
                when (state) {
                    RoastFinishState.Saving -> {
                        completionInProgress = true
                        completionError = null
                        notifyCompletion()
                    }
                    is RoastFinishState.Failed -> {
                        completionInProgress = false
                        completionError = state.message
                        notifyCompletion()
                    }
                    is RoastFinishState.Completed -> completionSucceeded(state.session)
                }
            },
        )
    }

    private fun publishWriteResult(writes: PendingJournalWrites, result: RoastSessionSaveResult) {
        handler.post {
            if (journalWrites !== writes) return@post
            handler.removeCallbacks(retryWrites)
            val previousNotice = pendingWriteError
            if (result.saved) {
                if (writeRetryPending) pendingWriteError = "本機資料曾保存失敗，待寫資料已補寫完成"
                writeRetryPending = false
            } else {
                writeRetryPending = true
                pendingWriteError = "本機資料保存失敗：${result.errorMessage}；正在重試"
                Log.e(TAG, requireNotNull(pendingWriteError))
                handler.postDelayed(retryWrites, WRITE_RETRY_DELAY_MS)
            }
            if (pendingWriteError != previousNotice) {
                listeners.toList().forEach { it.onPersistenceChanged(pendingWriteError) }
            }
        }
    }

    private fun completionSucceeded(session: RoastPersistedSession) {
        completionRetryState.markCompleted()
        completionError = null
        completionInProgress = false
        completedSession = session
        activeSessionContext = session
        runningProfile = null
        stopForeground()
        notifyCompletion()
    }

    fun clearCompletion() {
        completionRetryState.markCompleted()
        completionError = null
        completedSession = null
        notifyCompletion()
    }

    private fun notifyCompletion() {
        listeners.toList().forEach {
            it.onCompletionChanged(completionInProgress, completionRetryState.isPending, completionError, completedSession)
        }
    }

    private fun reportError(message: String) {
        Log.e(TAG, message)
        listeners.toList().forEach { it.onError(message) }
    }

    private fun isRecording() = session.snapshot().status == RoastSessionStatus.RUNNING

    companion object {
        private const val TAG = "RoastRecording"
        private const val RECONNECT_DELAY_MS = 3000L
        private const val WRITE_RETRY_DELAY_MS = 3000L
        @Volatile private var instance: RoastRuntime? = null

        fun get(context: Context): RoastRuntime = instance ?: synchronized(this) {
            instance ?: RoastRuntime(context.applicationContext).also { instance = it }
        }
    }
}
