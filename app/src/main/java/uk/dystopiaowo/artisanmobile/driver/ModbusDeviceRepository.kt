package uk.dystopiaowo.artisanmobile.driver

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import uk.dystopiaowo.artisanmobile.profile.ChannelProfile
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile
import uk.dystopiaowo.artisanmobile.profile.ProtocolKind
import uk.dystopiaowo.artisanmobile.protocol.ModbusExchangeDebug
import uk.dystopiaowo.artisanmobile.protocol.ModbusRtuClient
import uk.dystopiaowo.artisanmobile.transport.BluetoothClassicSppTransport
import uk.dystopiaowo.artisanmobile.transport.BluetoothSppModbusExchange

fun interface TimeSource {
    fun now(): Long
}

data class ChannelReading(
    val channelId: String,
    val slaveId: Int,
    val registerAddress: Int,
    val timestampMillis: Long,
    val rawValue: Int?,
    val scaledValue: Double?,
    val error: String?,
    val unit: String? = null,
)

data class ModbusSample(
    val timestampMillis: Long,
    val readings: List<ChannelReading>,
    val debug: ModbusExchangeDebug,
)

class ModbusDeviceRepository @JvmOverloads constructor(
    val profile: DeviceProfile,
    private val client: ModbusRtuClient,
    private val timeSource: TimeSource = TimeSource { System.currentTimeMillis() },
) : AutoCloseable {
    constructor(
        profile: DeviceProfile,
        transport: BluetoothClassicSppTransport,
        timeSource: TimeSource,
    ) : this(
        profile = profile,
        client = ModbusRtuClient(
            exchange = BluetoothSppModbusExchange(transport),
            timeoutMs = profile.protocol.responseTimeoutMs,
        ),
        timeSource = timeSource,
    )

    init {
        require(profile.protocol.kind == ProtocolKind.MODBUS_RTU) {
            "ModbusDeviceRepository requires a Modbus RTU profile"
        }
        require(profile.channels.isNotEmpty()) { "Device profile must define at least one channel" }
        require(profile.pollingIntervalMs > 0) { "pollingIntervalMs must be greater than zero" }
        require(profile.channels.all { it.quantity == 1 }) {
            "ModbusDeviceRepository currently supports one register per channel"
        }
    }

    fun pollOnce(): ModbusSample {
        val sampleTimestamp = timeSource.now()
        val readings = profile.channels.map { channel -> readChannel(channel, sampleTimestamp) }
        return ModbusSample(sampleTimestamp, readings, client.debugSnapshot())
    }

    private fun readChannel(channel: ChannelProfile, timestamp: Long): ChannelReading {
        return try {
            val raw = client.readHoldingRegister(channel.slaveId, channel.registerAddress)
            ChannelReading(
                channelId = channel.id,
                slaveId = channel.slaveId,
                registerAddress = channel.registerAddress,
                timestampMillis = timestamp,
                rawValue = raw,
                scaledValue = raw * channel.scale,
                error = null,
                unit = channel.unit,
            )
        } catch (error: Exception) {
            ChannelReading(
                channelId = channel.id,
                slaveId = channel.slaveId,
                registerAddress = channel.registerAddress,
                timestampMillis = timestamp,
                rawValue = null,
                scaledValue = null,
                error = error.message ?: error::class.simpleName,
                unit = channel.unit,
            )
        }
    }

    override fun close() {
        client.close()
    }
}

fun interface ModbusSampleListener {
    fun onSample(sample: ModbusSample)
}

class ModbusPollingSession @JvmOverloads constructor(
    private val repository: ModbusDeviceRepository,
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(),
) : AutoCloseable {
    private val lock = Any()
    private var pollingTask: ScheduledFuture<*>? = null

    @JvmOverloads
    fun start(listener: ModbusSampleListener, onFailure: (Exception) -> Unit = {}) {
        synchronized(lock) {
            if (pollingTask != null) return
            pollingTask = scheduler.scheduleWithFixedDelay(
                {
                    try {
                        listener.onSample(repository.pollOnce())
                    } catch (error: Exception) {
                        // A periodic executor silently cancels future runs if an exception escapes.
                        try {
                            onFailure(error)
                        } catch (_: Exception) {
                            // A diagnostic callback must not stop future polls either.
                        }
                    }
                },
                0,
                repository.profile.pollingIntervalMs,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    fun stop() {
        synchronized(lock) {
            pollingTask?.cancel(false)
            pollingTask = null
        }
    }

    override fun close() {
        stop()
        repository.close()
        scheduler.shutdownNow()
    }
}
