package uk.dystopiaowo.artisanmobile.transport

import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors

enum class SppConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class SppConnectionSnapshot(
    val state: SppConnectionState,
    val lastError: String? = null,
)

interface SppSocket {
    fun connect()

    fun close()

    fun inputStream(): InputStream

    fun outputStream(): OutputStream
}

fun interface SppSocketFactory {
    fun create(): SppSocket
}

fun interface SppErrorReporter {
    fun record(error: Exception)
}

class BluetoothClassicSppTransport @JvmOverloads constructor(
    private val socketFactory: SppSocketFactory,
    private val executor: Executor = Executors.newSingleThreadExecutor(),
    private val errorReporter: SppErrorReporter = SppErrorReporter { },
) {
    private val lock = Any()
    private val listeners = mutableSetOf<(SppConnectionSnapshot) -> Unit>()
    private var socket: SppSocket? = null
    private var currentSnapshot = SppConnectionSnapshot(SppConnectionState.DISCONNECTED)

    fun snapshot(): SppConnectionSnapshot = synchronized(lock) { currentSnapshot }

    fun addStateListener(listener: (SppConnectionSnapshot) -> Unit): () -> Unit {
        val current = synchronized(lock) {
            listeners += listener
            currentSnapshot
        }
        listener(current)
        return { synchronized(lock) { listeners -= listener } }
    }

    fun connect() {
        val changed = synchronized(lock) {
            if (currentSnapshot.state == SppConnectionState.CONNECTING ||
                currentSnapshot.state == SppConnectionState.CONNECTED
            ) {
                false
            } else {
                currentSnapshot = SppConnectionSnapshot(SppConnectionState.CONNECTING)
                true
            }
        }
        if (!changed) return
        notifyListeners()

        executor.execute {
            var candidate: SppSocket? = null
            try {
                candidate = socketFactory.create()
                val accepted = synchronized(lock) {
                    if (currentSnapshot.state == SppConnectionState.CONNECTING) {
                        socket = candidate
                        true
                    } else {
                        false
                    }
                }
                if (!accepted) {
                    closeQuietly(candidate)
                    return@execute
                }

                candidate.connect()

                val connected = synchronized(lock) {
                    if (currentSnapshot.state == SppConnectionState.CONNECTING && socket === candidate) {
                        currentSnapshot = SppConnectionSnapshot(SppConnectionState.CONNECTED)
                        true
                    } else {
                        false
                    }
                }
                if (connected) {
                    notifyListeners()
                } else {
                    closeQuietly(candidate)
                }
            } catch (error: Exception) {
                val changedToError = synchronized(lock) {
                    if (currentSnapshot.state == SppConnectionState.CONNECTING && socket === candidate) {
                        socket = null
                        currentSnapshot = SppConnectionSnapshot(
                            state = SppConnectionState.ERROR,
                            lastError = error.message ?: error::class.simpleName,
                        )
                        true
                    } else {
                        false
                    }
                }
                closeQuietly(candidate)
                if (changedToError) {
                    errorReporter.record(error)
                    notifyListeners()
                }
            }
        }
    }

    @JvmOverloads
    fun disconnect(reason: String? = null) {
        val oldSocket = synchronized(lock) {
            val previous = socket
            socket = null
            currentSnapshot = SppConnectionSnapshot(SppConnectionState.DISCONNECTED, reason)
            previous
        }
        closeQuietly(oldSocket)
        notifyListeners()
    }

    fun reconnect() {
        disconnect()
        connect()
    }

    fun inputStream(): InputStream = synchronized(lock) {
        check(currentSnapshot.state == SppConnectionState.CONNECTED) { "SPP transport is not connected" }
        checkNotNull(socket).inputStream()
    }

    fun outputStream(): OutputStream = synchronized(lock) {
        check(currentSnapshot.state == SppConnectionState.CONNECTED) { "SPP transport is not connected" }
        checkNotNull(socket).outputStream()
    }

    private fun notifyListeners() {
        val current = synchronized(lock) { currentSnapshot }
        val currentListeners = synchronized(lock) { listeners.toList() }
        currentListeners.forEach { it(current) }
    }

    private fun closeQuietly(socket: SppSocket?) {
        try {
            socket?.close()
        } catch (_: Exception) {
            // Closing a failed or already closed socket must not change the state outcome.
        }
    }
}
