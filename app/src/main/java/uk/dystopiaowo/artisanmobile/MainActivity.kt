package uk.dystopiaowo.artisanmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executors
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import uk.dystopiaowo.artisanmobile.domain.BluetoothDeviceInfo
import uk.dystopiaowo.artisanmobile.driver.ChannelReading
import uk.dystopiaowo.artisanmobile.driver.ModbusDeviceRepository
import uk.dystopiaowo.artisanmobile.driver.ModbusPollingSession
import uk.dystopiaowo.artisanmobile.driver.ModbusSample
import uk.dystopiaowo.artisanmobile.driver.ModbusSampleListener
import uk.dystopiaowo.artisanmobile.profile.ActiveProfileManager
import uk.dystopiaowo.artisanmobile.profile.ChannelProfile
import uk.dystopiaowo.artisanmobile.profile.DeviceProfileFormatException
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile
import uk.dystopiaowo.artisanmobile.profile.DeviceProfileHydrator
import uk.dystopiaowo.artisanmobile.profile.DeviceProfileImportException
import uk.dystopiaowo.artisanmobile.profile.DeviceProfileJsonCodec
import uk.dystopiaowo.artisanmobile.profile.DeviceProfileRevision
import uk.dystopiaowo.artisanmobile.profile.BuiltInDeviceProfiles
import uk.dystopiaowo.artisanmobile.profile.DeviceProfileRegistry
import uk.dystopiaowo.artisanmobile.profile.defaultChannelSemanticRole
import uk.dystopiaowo.artisanmobile.profile.ImportedDeviceProfile
import uk.dystopiaowo.artisanmobile.profile.LocalDeviceProfileImporter
import uk.dystopiaowo.artisanmobile.profile.ProfileLoadFailure
import uk.dystopiaowo.artisanmobile.profile.SharedPreferencesActiveProfileIdStore
import uk.dystopiaowo.artisanmobile.roast.RoastChannelReading
import uk.dystopiaowo.artisanmobile.roast.RoastChannelSemanticRole
import uk.dystopiaowo.artisanmobile.roast.RoastProfileMetadata
import uk.dystopiaowo.artisanmobile.roast.RoastSample
import uk.dystopiaowo.artisanmobile.roast.RoastSession
import uk.dystopiaowo.artisanmobile.roast.RoastSessionObserver
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.transport.AndroidBluetoothDeviceRepository
import uk.dystopiaowo.artisanmobile.transport.BluetoothAccessException
import uk.dystopiaowo.artisanmobile.transport.BluetoothClassicSppTransport
import uk.dystopiaowo.artisanmobile.transport.BluetoothDeviceRepository
import uk.dystopiaowo.artisanmobile.transport.BluetoothPermissionController
import uk.dystopiaowo.artisanmobile.transport.BluetoothSppTransportRegistry
import uk.dystopiaowo.artisanmobile.transport.SelectedDeviceAddressState
import uk.dystopiaowo.artisanmobile.transport.SppConnectionSnapshot
import uk.dystopiaowo.artisanmobile.transport.SppConnectionState
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorChannelUiState
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorConnectionUiState
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorDebugUiState
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorScreen
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorUiState
import uk.dystopiaowo.artisanmobile.ui.profile.ProfileFailureUiState
import uk.dystopiaowo.artisanmobile.ui.profile.ProfileOptionUiState
import uk.dystopiaowo.artisanmobile.ui.profile.ProfileScreen
import uk.dystopiaowo.artisanmobile.ui.profile.ProfileUiState
import uk.dystopiaowo.artisanmobile.ui.roast.RoastSessionViewModel
import uk.dystopiaowo.artisanmobile.ui.roast.RoastChartChannelDefinition
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme
import uk.dystopiaowo.artisanmobile.ui.theme.SharedPreferencesThemeModeStore
import uk.dystopiaowo.artisanmobile.ui.theme.ThemeMode
import uk.dystopiaowo.artisanmobile.ui.theme.ThemeModeController

class MainActivity : ComponentActivity() {
    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        renderPermissionState()
    }

    private val profileFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let(::importProfile)
    }

    private val profileImportExecutor = Executors.newSingleThreadExecutor()

    private lateinit var permissionController: BluetoothPermissionController
    private lateinit var deviceRepository: BluetoothDeviceRepository
    private lateinit var activeProfileManager: ActiveProfileManager
    private lateinit var profileRegistry: DeviceProfileRegistry
    private lateinit var profileImporter: LocalDeviceProfileImporter
    private lateinit var activeProfile: DeviceProfile
    private lateinit var themeModeController: ThemeModeController

    private var monitorState by mutableStateOf(MonitorUiState(profileName = ""))
    private var debugState by mutableStateOf(MonitorDebugUiState())
    private var profileState by mutableStateOf(ProfileUiState(activeProfileName = "", activeProfileId = ""))
    private var profileHydrationFailures: List<ProfileLoadFailure> = emptyList()
    private var profileHydrationFallbackFromId: String? = null
    private lateinit var roastSessionViewModel: RoastSessionViewModel
    private var roastSessionState by mutableStateOf(
        RoastSessionSnapshot(status = RoastSessionStatus.IDLE),
    )
    private var removeRoastSessionObserver: AutoCloseable? = null
    private var showingProfileManager by mutableStateOf(false)
    private var activeTransport: BluetoothClassicSppTransport? = null
    private var removeTransportListener: (() -> Unit)? = null
    private var selectedDeviceAddress: String? = null
    private var selectedDevice: BluetoothDeviceInfo? = null
    private var pollingSession: ModbusPollingSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        roastSessionViewModel = ViewModelProvider(this)[RoastSessionViewModel::class.java]
        roastSessionState = roastSession.snapshot()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showingProfileManager) {
                    showMonitor()
                } else {
                    finish()
                }
            }
        })
        selectedDeviceAddress = SelectedDeviceAddressState.restore(
            savedInstanceState?.getString(KEY_SELECTED_DEVICE_ADDRESS),
        )
        permissionController = BluetoothPermissionController(this)
        profileRegistry = DeviceProfileRegistry(BuiltInDeviceProfiles.OLOMO)
        activeProfileManager = ActiveProfileManager(
            profileRegistry,
            SharedPreferencesActiveProfileIdStore(this),
        )
        val hydration = DeviceProfileHydrator(
            registry = profileRegistry,
            activeProfileManager = activeProfileManager,
        ).hydrateDirectory(filesDir.resolve(PROFILE_DIRECTORY_NAME))
        activeProfile = hydration.activeProfile
        profileHydrationFailures = hydration.failures
        profileHydrationFallbackFromId = hydration.fallbackFromProfileId
        profileImporter = LocalDeviceProfileImporter()
        themeModeController = ThemeModeController(SharedPreferencesThemeModeStore(this))
        deviceRepository = AndroidBluetoothDeviceRepository(this, permissionController)
        removeRoastSessionObserver = roastSession.observe(RoastSessionObserver { snapshot ->
            runOnUiThread { roastSessionState = snapshot }
        })
        monitorState = MonitorUiState(
            profileName = activeProfile.displayName,
            selectedDeviceAddress = selectedDeviceAddress,
            channels = activeProfile.channels.mapIndexed(::initialChannelState),
            themeMode = themeModeController.currentMode(),
        )
        profileState = profileStateFor(
            notice = hydration.fallbackFromProfileId?.let(::profileFallbackNotice),
            noticeKind = if (hydration.fallbackFromProfileId != null) {
                ArtisanStatusKind.WARNING
            } else {
                ArtisanStatusKind.INFO
            },
        )

        setContent {
            ArtisanTheme(mode = monitorState.themeMode) {
                if (showingProfileManager) {
                    ProfileScreen(
                        state = profileState,
                        onBackToMonitor = ::showMonitor,
                        onImportProfile = ::requestProfileImport,
                        onSelectProfile = ::selectProfile,
                        onDryEndTemperatureChanged = ::updateDryEndTemperature,
                        onThemeModeSelected = ::selectThemeMode,
                    )
                } else {
                    MonitorScreen(
                        state = monitorState,
                        debug = debugState,
                        onConnect = ::connectDevice,
                        onDisconnect = ::disconnectDevice,
                        onReconnect = ::reconnectDevice,
                        onRequestBluetoothPermission = ::requestBluetoothPermissions,
                        onRefreshDevices = ::refreshDevices,
                        onChannelMapping = ::showChannelMappingNotice,
                        onDebugToggle = ::toggleDebugPanel,
                        onThemeModeSelected = ::selectThemeMode,
                        onProfileManagement = ::showProfiles,
                        roastSession = roastSessionState,
                        roastChartChannels = roastChartChannelDefinitions(),
                        onStartRoastSession = ::startRoastSession,
                        onStopRoastSession = ::stopRoastSession,
                    )
                }
            }
        }
        renderPermissionState()
    }

    override fun onResume() {
        super.onResume()
        if (::permissionController.isInitialized) {
            renderPermissionState()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_SELECTED_DEVICE_ADDRESS, selectedDeviceAddress)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        stopPolling()
        removeTransportListener?.invoke()
        removeTransportListener = null
        removeRoastSessionObserver?.close()
        removeRoastSessionObserver = null
        if (isFinishing) {
            activeTransport?.disconnect()
        }
        profileImportExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun selectThemeMode(mode: ThemeMode) {
        themeModeController.setMode(mode)
        monitorState = monitorState.copy(themeMode = mode)
        profileState = profileState.copy(themeMode = mode)
    }

    private fun showProfiles() {
        profileState = profileStateFor(
            notice = profileState.notice,
            noticeKind = profileState.noticeKind,
            importing = profileState.importing,
        )
        showingProfileManager = true
    }

    private fun showMonitor() {
        showingProfileManager = false
    }

    private fun requestProfileImport() {
        if (!profileState.importing) {
            profileFileLauncher.launch(arrayOf("application/json", "text/plain"))
        }
    }

    private fun importProfile(uri: android.net.Uri) {
        val existingProfileIds = profileRegistry.all().map(DeviceProfile::id).toSet()
        profileState = profileState.copy(importing = true, notice = null)
        profileImportExecutor.execute {
            try {
                val input = contentResolver.openInputStream(uri)
                    ?: throw DeviceProfileImportException("無法讀取選取的 Profile 檔案")
                val json = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val imported = profileImporter.importJson(
                    json = json,
                    directory = filesDir.resolve(PROFILE_DIRECTORY_NAME),
                    existingProfileIds = existingProfileIds,
                )
                runOnUiThread { finishProfileImport(imported) }
            } catch (error: Exception) {
                runOnUiThread {
                    profileState = profileState.copy(
                        importing = false,
                        notice = profileErrorMessage(error),
                        noticeKind = ArtisanStatusKind.ERROR,
                    )
                }
            }
        }
    }

    private fun finishProfileImport(imported: ImportedDeviceProfile) {
        try {
            check(roastSessionState.status != RoastSessionStatus.RUNNING) {
                "請先停止烘焙 Session，再切換或匯入 Profile"
            }
            if (profileRegistry.find(imported.profile.id) != null) {
                throw DeviceProfileImportException("設定檔 ID「${imported.profile.id}」已存在，無法重複匯入")
            }
            activeProfile = activeProfileManager.registerAndActivate(imported.profile)
            resetDeviceSession()
            monitorState = monitorStateForActiveProfile()
            profileState = profileStateFor(
                notice = "已匯入並切換至 ${activeProfile.displayName}",
                noticeKind = ArtisanStatusKind.CONNECTED,
            )
            renderPermissionState()
        } catch (error: Exception) {
            imported.file.delete()
            profileState = profileState.copy(
                importing = false,
                notice = profileErrorMessage(error),
                noticeKind = ArtisanStatusKind.ERROR,
            )
        }
    }

    private fun selectProfile(profileId: String) {
        if (profileId == activeProfile.id) return
        try {
            check(roastSessionState.status != RoastSessionStatus.RUNNING) {
                "請先停止烘焙 Session，再切換或匯入 Profile"
            }
            activeProfile = activeProfileManager.selectProfile(profileId)
            resetDeviceSession()
            monitorState = monitorStateForActiveProfile()
            profileState = profileStateFor(
                notice = "已切換至 ${activeProfile.displayName}",
                noticeKind = ArtisanStatusKind.CONNECTED,
            )
            renderPermissionState()
        } catch (error: Exception) {
            profileState = profileState.copy(
                notice = profileErrorMessage(error),
                noticeKind = ArtisanStatusKind.ERROR,
            )
        }
    }

    private fun resetDeviceSession() {
        stopPolling()
        removeTransportListener?.invoke()
        removeTransportListener = null
        activeTransport?.disconnect()
        activeTransport = null
        selectedDevice = null
        selectedDeviceAddress = null
        debugState = MonitorDebugUiState()
    }

    private fun startRoastSession() {
        if (roastSessionState.status != RoastSessionStatus.IDLE) return
        roastSession.start(
            profile = RoastProfileMetadata(
                profileId = activeProfile.id,
                profileVersion = DeviceProfileRevision.fingerprint(activeProfile),
            ),
        )
        monitorState = monitorState.copy(notice = "已開始烘焙 Session")
    }

    private fun stopRoastSession() {
        if (roastSessionState.status != RoastSessionStatus.RUNNING) return
        val stopped = roastSession.stop()
        monitorState = monitorState.copy(
            notice = "已停止烘焙 Session，共 ${stopped.samples.size} 筆 sample",
        )
    }

    private fun monitorStateForActiveProfile(): MonitorUiState = MonitorUiState(
        profileName = activeProfile.displayName,
        channels = activeProfile.channels.mapIndexed(::initialChannelState),
        themeMode = monitorState.themeMode,
    )

    private fun roastChartChannelDefinitions(): List<RoastChartChannelDefinition> =
        activeProfile.channels.take(2).mapIndexed { index, channel ->
            RoastChartChannelDefinition(
                channelId = channel.id,
                label = channelSemanticLabel(channel.id, index),
                unit = channel.unit,
            )
        }

    private fun channelSemanticLabel(channelId: String, index: Int): String = when (
        defaultChannelSemanticRole(activeProfile.id, channelId)
    ) {
        RoastChannelSemanticRole.ET -> "爐溫（ET）"
        RoastChannelSemanticRole.BT -> "豆溫（BT）"
        RoastChannelSemanticRole.OTHER -> "通道 ${index + 1}"
    }

    private fun profileStateFor(
        notice: String? = profileHydrationFallbackFromId?.let(::profileFallbackNotice),
        noticeKind: ArtisanStatusKind = ArtisanStatusKind.INFO,
        importing: Boolean = false,
    ): ProfileUiState = ProfileUiState(
        activeProfileName = activeProfile.displayName,
        activeProfileId = activeProfile.id,
        dryEndTemperatureC = getSharedPreferences("roast-settings", MODE_PRIVATE)
            .getString("dryEndTemperatureC:${activeProfile.id}", "")
            .orEmpty(),
        profiles = profileRegistry.all().map { profile ->
            ProfileOptionUiState(
                displayName = profile.displayName,
                id = profile.id,
                active = profile.id == activeProfile.id,
            )
        },
        failures = profileHydrationFailures.map { failure ->
            ProfileFailureUiState(failure.source, failure.error)
        },
        importing = importing,
        notice = notice,
        noticeKind = noticeKind,
        themeMode = monitorState.themeMode,
    )

    private fun updateDryEndTemperature(value: String) {
        profileState = profileState.copy(dryEndTemperatureC = value)
        getSharedPreferences("roast-settings", MODE_PRIVATE)
            .edit()
            .putString("dryEndTemperatureC:${activeProfile.id}", value.trim())
            .apply()
    }

    private fun profileFallbackNotice(profileId: String): String =
        "原設定檔「$profileId」不存在或失效，已改用內建 OLOMO"

    private fun profileErrorMessage(error: Throwable): String = when (error) {
        is DeviceProfileFormatException -> "設定檔格式錯誤：${error.message}"
        is DeviceProfileImportException -> error.message ?: "設定檔匯入失敗"
        else -> "設定檔匯入失敗：${error.message ?: error::class.simpleName}"
    }

    private fun toggleDebugPanel() {
        monitorState = monitorState.copy(debugExpanded = !monitorState.debugExpanded)
    }

    private fun showChannelMappingNotice() {
        monitorState = monitorState.copy(
            notice = "通道對應：目前保留通道 1／通道 2，尚未指定 BT／ET",
        )
    }

    private fun requestBluetoothPermissions() {
        val missing = permissionController.missingRuntimePermissions()
        if (missing.isEmpty()) {
            renderPermissionState()
        } else {
            bluetoothPermissionLauncher.launch(missing)
        }
    }

    private fun renderPermissionState() {
        val missing = permissionController.missingRuntimePermissions()
        if (missing.isEmpty()) {
            monitorState = monitorState.copy(
                permissionMessage = "",
                canRequestBluetoothPermission = false,
            )
            refreshDevices()
        } else {
            stopPolling()
            monitorState = monitorState.copy(
                pairedDevices = emptyList(),
                permissionMessage = "需要 Android Bluetooth 權限才能列出已配對裝置",
                canRequestBluetoothPermission = true,
            )
        }
    }

    private fun refreshDevices() {
        try {
            showDevices(deviceRepository.listPairedDevices(activeProfile))
            monitorState = monitorState.copy(
                permissionMessage = "",
                canRequestBluetoothPermission = false,
                notice = "",
            )
        } catch (error: BluetoothAccessException) {
            showDevices(emptyList())
            monitorState = monitorState.copy(
                permissionMessage = "無法讀取 Bluetooth：${error.message}",
                canRequestBluetoothPermission = false,
            )
        }
    }

    private fun showDevices(devices: List<BluetoothDeviceInfo>) {
        monitorState = monitorState.copy(pairedDevices = devices)
        val restoredDevice = devices.firstOrNull { it.address == selectedDeviceAddress }
        if (restoredDevice != null) {
            bindTransport(restoredDevice)
        } else {
            selectedDevice = null
            selectedDeviceAddress = null
            debugState = debugState.copy(mac = "—")
            monitorState = monitorState.copy(
                selectedDeviceName = null,
                selectedDeviceAddress = null,
            )
        }
    }

    private fun connectDevice(device: BluetoothDeviceInfo) {
        selectedDeviceAddress = device.address
        bindTransport(device)
        activeTransport?.connect()
    }

    private fun disconnectDevice(device: BluetoothDeviceInfo) {
        selectedDeviceAddress = device.address
        bindTransport(device)
        activeTransport?.disconnect()
    }

    private fun reconnectDevice(device: BluetoothDeviceInfo) {
        selectedDeviceAddress = device.address
        bindTransport(device)
        activeTransport?.reconnect()
    }

    private fun bindTransport(device: BluetoothDeviceInfo) {
        val transport = BluetoothSppTransportRegistry.getOrCreate(this, activeProfile, device)
        selectedDevice = device
        selectedDeviceAddress = device.address
        monitorState = monitorState.copy(
            selectedDeviceName = device.name,
            selectedDeviceAddress = device.address,
            notice = "",
        )
        debugState = debugState.copy(mac = device.address)
        if (activeTransport === transport) {
            renderConnectionState(transport.snapshot())
            return
        }

        stopPolling()
        removeTransportListener?.invoke()
        removeTransportListener = null
        activeTransport = transport
        removeTransportListener = transport.addStateListener { snapshot ->
            runOnUiThread { renderConnectionState(snapshot) }
        }
    }

    private fun renderConnectionState(snapshot: SppConnectionSnapshot) {
        val state = when (snapshot.state) {
            SppConnectionState.DISCONNECTED -> MonitorConnectionUiState.DISCONNECTED
            SppConnectionState.CONNECTING -> MonitorConnectionUiState.CONNECTING
            SppConnectionState.CONNECTED -> MonitorConnectionUiState.CONNECTED
            SppConnectionState.ERROR -> MonitorConnectionUiState.ERROR
        }
        monitorState = monitorState.copy(
            connectionState = state,
            connectionDetail = snapshot.lastError,
        )
        if (snapshot.state == SppConnectionState.CONNECTED) {
            selectedDevice?.let { startPolling(it) }
        } else {
            stopPolling()
        }
    }

    private fun startPolling(device: BluetoothDeviceInfo) {
        if (pollingSession != null) return
        val transport = activeTransport ?: return
        val repository = ModbusDeviceRepository(
            profile = activeProfile,
            transport = transport,
            timeSource = { System.currentTimeMillis() },
        )
        pollingSession = ModbusPollingSession(repository).also { session ->
            session.start(ModbusSampleListener { sample ->
                runOnUiThread { renderSample(sample, device) }
            })
        }
    }

    private fun stopPolling() {
        pollingSession?.close()
        pollingSession = null
    }

    private fun renderSample(sample: ModbusSample, device: BluetoothDeviceInfo) {
        roastSession.accept(sample.toRoastSample())
        val channels = activeProfile.channels.mapIndexed { index, channel ->
            val reading = sample.readings.firstOrNull { it.channelId == channel.id }
            channelStateFromReading(index, channel, reading)
        }
        monitorState = monitorState.copy(
            selectedDeviceName = device.name,
            selectedDeviceAddress = device.address,
            lastUpdate = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(
                Date(sample.timestampMillis),
            ),
            channels = channels,
        )
        debugState = MonitorDebugUiState(
            mac = device.address,
            lastTxHex = sample.debug.lastTxHex ?: "—",
            lastRxHex = sample.debug.lastRxHex ?: "—",
            responseTime = sample.debug.responseTimeMs?.let { "$it ms" } ?: "—",
            crc = when (sample.debug.crcValid) {
                true -> "OK"
                false -> "FAIL"
                null -> "—"
            },
            lastError = sample.debug.lastError ?: "—",
        )
    }

    private fun initialChannelState(index: Int, channel: ChannelProfile): MonitorChannelUiState =
        MonitorChannelUiState(
            label = "Channel ${index + 1}",
            unit = channel.unit,
        )

    private fun channelStateFromReading(
        index: Int,
        channel: ChannelProfile,
        reading: ChannelReading?,
    ): MonitorChannelUiState = MonitorChannelUiState(
        label = "Channel ${index + 1}",
        rawValue = reading?.rawValue?.toString() ?: "—",
        value = reading?.scaledValue?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
        unit = reading?.unit ?: channel.unit,
        error = reading?.error,
    )

    private fun ModbusSample.toRoastSample(): RoastSample = RoastSample(
        timestampMillis = timestampMillis,
        readings = readings.map { reading ->
            RoastChannelReading(
                channelId = reading.channelId,
                value = reading.scaledValue,
                unit = reading.unit,
                error = reading.error,
                rawValue = reading.rawValue,
            )
        },
    )

    companion object {
        private const val KEY_SELECTED_DEVICE_ADDRESS = "selectedDeviceAddress"
        private const val PROFILE_DIRECTORY_NAME = "device-profiles"
    }

    private val roastSession: RoastSession
        get() = roastSessionViewModel.session
}
