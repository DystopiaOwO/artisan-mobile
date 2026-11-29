package uk.dystopiaowo.artisanmobile.transport

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import uk.dystopiaowo.artisanmobile.protocol.ModbusRtuExchange
import uk.dystopiaowo.artisanmobile.protocol.ModbusShortFrameException
import uk.dystopiaowo.artisanmobile.protocol.ModbusTimeoutException

class BluetoothSppModbusExchange @JvmOverloads constructor(
    private val transport: BluetoothClassicSppTransport,
    private val readExecutor: ExecutorService = Executors.newSingleThreadExecutor(),
) : ModbusRtuExchange, AutoCloseable {
    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        require(request.size >= 6) { "Modbus request is missing the FC03 header" }
        require((request[1].toInt() and 0xFF) == 0x03) { "Only FC03 is supported by this exchange" }

        val output = transport.outputStream()
        val input = transport.inputStream()
        output.write(request)
        output.flush()

        val readTask = FutureTask<ByteArray> { readResponse(input) }
        readExecutor.execute(readTask)
        return try {
            readTask.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (error: TimeoutException) {
            readTask.cancel(true)
            transport.disconnect("Modbus response timed out after $timeoutMs ms")
            throw ModbusTimeoutException("Modbus response timed out after $timeoutMs ms", error)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            readTask.cancel(true)
            throw ModbusTimeoutException("Modbus exchange was interrupted", error)
        } catch (error: ExecutionException) {
            throw error.cause as? Exception ?: IOException("Modbus response read failed", error.cause)
        }
    }

    private fun readResponse(input: InputStream): ByteArray {
        val header = readFully(input, 3)
        val functionCode = header[1].toInt() and 0xFF
        val remaining = if (functionCode == 0x83) {
            2
        } else {
            (header[2].toInt() and 0xFF) + 2
        }
        return ByteArrayOutputStream(3 + remaining).apply {
            write(header)
            write(readFully(input, remaining))
        }.toByteArray()
    }

    private fun readFully(input: InputStream, length: Int): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(result, offset, length - offset)
            if (count < 0) {
                throw ModbusShortFrameException(
                    "Bluetooth SPP stream ended after $offset of $length response bytes"
                )
            }
            if (count == 0) {
                val value = input.read()
                if (value < 0) {
                    throw ModbusShortFrameException(
                        "Bluetooth SPP stream ended after $offset of $length response bytes"
                    )
                }
                result[offset++] = value.toByte()
            } else {
                offset += count
            }
        }
        return result
    }

    override fun close() {
        readExecutor.shutdownNow()
    }
}
