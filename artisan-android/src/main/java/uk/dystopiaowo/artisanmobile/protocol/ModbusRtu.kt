package uk.dystopiaowo.artisanmobile.protocol

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

private const val READ_HOLDING_REGISTERS = 0x03
private const val EXCEPTION_FUNCTION_MASK = 0x80
private const val MIN_RTU_FRAME_LENGTH = 5
private const val MAX_READ_REGISTERS = 125

object ModbusCrc16 {
    @JvmStatic
    fun calculate(data: ByteArray): Int = calculate(data, 0, data.size)

    @JvmStatic
    fun calculate(data: ByteArray, offset: Int, length: Int): Int {
        require(offset >= 0 && length >= 0 && offset <= data.size - length) {
            "CRC range is outside the byte array"
        }

        var crc = 0xFFFF
        for (index in offset until offset + length) {
            crc = crc xor (data[index].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x0001) != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }
}

data class ModbusReadHoldingRegistersResponse(
    val slaveId: Int,
    val functionCode: Int,
    val registers: List<Int>,
)

data class ModbusExchangeDebug(
    val lastTxHex: String? = null,
    val lastRxHex: String? = null,
    val responseTimeMs: Long? = null,
    val crcValid: Boolean? = null,
    val lastError: String? = null,
)

open class ModbusProtocolException(message: String) : IOException(message)

class ModbusShortFrameException(message: String) : ModbusProtocolException(message)

class ModbusInvalidFrameLengthException(message: String) : ModbusProtocolException(message)

class ModbusCrcException(
    val expectedCrc: Int,
    val actualCrc: Int,
) : ModbusProtocolException(
    "CRC mismatch: expected 0x${expectedCrc.toString(16).padStart(4, '0')}, " +
        "received 0x${actualCrc.toString(16).padStart(4, '0')}"
)

class ModbusSlaveIdException(
    val expectedSlaveId: Int,
    val actualSlaveId: Int,
) : ModbusProtocolException(
    "Unexpected slave ID: expected $expectedSlaveId, received $actualSlaveId"
)

class ModbusFunctionCodeException(
    val expectedFunctionCode: Int,
    val actualFunctionCode: Int,
) : ModbusProtocolException(
    "Unexpected function code: expected 0x${expectedFunctionCode.toString(16)}, " +
        "received 0x${actualFunctionCode.toString(16)}"
)

class ModbusByteCountException(
    val expectedByteCount: Int,
    val actualByteCount: Int,
) : ModbusProtocolException(
    "Unexpected byte count: expected $expectedByteCount, received $actualByteCount"
)

class ModbusExceptionResponseException(
    val slaveId: Int,
    val functionCode: Int,
    val exceptionCode: Int,
) : ModbusProtocolException(
    "Modbus exception response: slave $slaveId, function 0x${functionCode.toString(16)}, " +
        "exception 0x${exceptionCode.toString(16)}"
)

class ModbusTimeoutException @JvmOverloads constructor(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

object ModbusRtuCodec {
    @JvmStatic
    fun encodeReadHoldingRegisters(slaveId: Int, startAddress: Int, quantity: Int): ByteArray {
        validateRequestArguments(slaveId, startAddress, quantity)

        val frame = ByteArray(8)
        frame[0] = slaveId.toByte()
        frame[1] = READ_HOLDING_REGISTERS.toByte()
        frame[2] = (startAddress ushr 8).toByte()
        frame[3] = startAddress.toByte()
        frame[4] = (quantity ushr 8).toByte()
        frame[5] = quantity.toByte()
        appendCrc(frame)
        return frame
    }

    @JvmStatic
    @Throws(ModbusProtocolException::class)
    fun parseReadHoldingRegisters(
        frame: ByteArray,
        expectedSlaveId: Int,
        quantity: Int,
    ): ModbusReadHoldingRegistersResponse {
        validateExpectedArguments(expectedSlaveId, quantity)
        if (frame.size < 2) {
            throw ModbusShortFrameException("Modbus response is shorter than slave/function header")
        }

        val actualSlaveId = unsigned(frame[0])
        if (actualSlaveId != expectedSlaveId) {
            throw ModbusSlaveIdException(expectedSlaveId, actualSlaveId)
        }

        val actualFunctionCode = unsigned(frame[1])
        if (actualFunctionCode == (READ_HOLDING_REGISTERS or EXCEPTION_FUNCTION_MASK)) {
            if (frame.size < MIN_RTU_FRAME_LENGTH) {
                throw ModbusShortFrameException("Modbus exception response is incomplete")
            }
            if (frame.size != MIN_RTU_FRAME_LENGTH) {
                throw ModbusInvalidFrameLengthException(
                    "Modbus exception response must contain exactly $MIN_RTU_FRAME_LENGTH bytes"
                )
            }
            validateCrc(frame)
            throw ModbusExceptionResponseException(
                slaveId = actualSlaveId,
                functionCode = actualFunctionCode,
                exceptionCode = unsigned(frame[2]),
            )
        }

        if (actualFunctionCode != READ_HOLDING_REGISTERS) {
            throw ModbusFunctionCodeException(READ_HOLDING_REGISTERS, actualFunctionCode)
        }
        if (frame.size < 3) {
            throw ModbusShortFrameException("Modbus response is missing byte count")
        }

        val actualByteCount = unsigned(frame[2])
        val expectedByteCount = quantity * 2
        if (actualByteCount != expectedByteCount) {
            throw ModbusByteCountException(expectedByteCount, actualByteCount)
        }

        val expectedFrameLength = MIN_RTU_FRAME_LENGTH + expectedByteCount
        if (frame.size < expectedFrameLength) {
            throw ModbusShortFrameException(
                "Modbus response is incomplete: expected $expectedFrameLength bytes, received ${frame.size}"
            )
        }
        if (frame.size != expectedFrameLength) {
            throw ModbusInvalidFrameLengthException(
                "Modbus response must contain exactly $expectedFrameLength bytes, received ${frame.size}"
            )
        }
        validateCrc(frame)

        val registers = (0 until quantity).map { index ->
            val high = unsigned(frame[3 + index * 2])
            val low = unsigned(frame[4 + index * 2])
            (high shl 8) or low
        }
        return ModbusReadHoldingRegistersResponse(
            slaveId = actualSlaveId,
            functionCode = actualFunctionCode,
            registers = registers,
        )
    }

    private fun appendCrc(frame: ByteArray) {
        val crc = ModbusCrc16.calculate(frame, 0, frame.size - 2)
        frame[frame.size - 2] = (crc and 0xFF).toByte()
        frame[frame.size - 1] = (crc ushr 8).toByte()
    }

    private fun validateCrc(frame: ByteArray) {
        val expectedCrc = ModbusCrc16.calculate(frame, 0, frame.size - 2)
        val actualCrc = unsigned(frame[frame.size - 2]) or (unsigned(frame[frame.size - 1]) shl 8)
        if (actualCrc != expectedCrc) {
            throw ModbusCrcException(expectedCrc, actualCrc)
        }
    }

    private fun validateRequestArguments(slaveId: Int, startAddress: Int, quantity: Int) {
        validateExpectedArguments(slaveId, quantity)
        require(startAddress in 0..0xFFFF) { "startAddress must be between 0 and 65535" }
    }

    private fun validateExpectedArguments(slaveId: Int, quantity: Int) {
        require(slaveId in 1..247) { "slaveId must be between 1 and 247" }
        require(quantity in 1..MAX_READ_REGISTERS) {
            "quantity must be between 1 and $MAX_READ_REGISTERS"
        }
    }

    private fun unsigned(value: Byte): Int = value.toInt() and 0xFF
}

fun interface ModbusRtuExchange {
    @Throws(Exception::class)
    fun exchange(request: ByteArray, timeoutMs: Long): ByteArray
}

class ModbusRtuClient @JvmOverloads constructor(
    private val exchange: ModbusRtuExchange,
    private val timeoutMs: Long = 400,
) : AutoCloseable {
    private val transactionLock = Any()
    private var currentDebug = ModbusExchangeDebug()

    init {
        require(timeoutMs > 0) { "timeoutMs must be greater than zero" }
    }

    fun readHoldingRegisters(slaveId: Int, startAddress: Int, quantity: Int): List<Int> =
        synchronized(transactionLock) {
            val request = ModbusRtuCodec.encodeReadHoldingRegisters(slaveId, startAddress, quantity)
            val startedAt = System.nanoTime()
            var response: ByteArray? = null
            try {
                response = exchangeWithTimeout(request)
                val parsed = ModbusRtuCodec.parseReadHoldingRegisters(response, slaveId, quantity)
                currentDebug = ModbusExchangeDebug(
                    lastTxHex = request.toHex(),
                    lastRxHex = response.toHex(),
                    responseTimeMs = elapsedMillis(startedAt),
                    crcValid = true,
                )
                parsed.registers
            } catch (error: Exception) {
                currentDebug = ModbusExchangeDebug(
                    lastTxHex = request.toHex(),
                    lastRxHex = response?.toHex(),
                    responseTimeMs = elapsedMillis(startedAt),
                    crcValid = when (error) {
                        is ModbusCrcException -> false
                        is ModbusExceptionResponseException -> true
                        else -> null
                    },
                    lastError = error.message ?: error::class.simpleName,
                )
                throw error
            }
        }

    fun readHoldingRegister(slaveId: Int, startAddress: Int): Int =
        readHoldingRegisters(slaveId, startAddress, 1).single()

    fun debugSnapshot(): ModbusExchangeDebug = synchronized(transactionLock) { currentDebug }

    override fun close() {
        (exchange as? AutoCloseable)?.close()
    }

    private fun exchangeWithTimeout(request: ByteArray): ByteArray {
        try {
            val response = exchange.exchange(request, timeoutMs)
            if (response.isEmpty()) {
                throw ModbusTimeoutException("Modbus response timed out after ${timeoutMs} ms")
            }
            return response
        } catch (error: ModbusTimeoutException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw ModbusTimeoutException("Modbus response timed out after ${timeoutMs} ms", error)
        } catch (error: TimeoutException) {
            throw ModbusTimeoutException("Modbus response timed out after ${timeoutMs} ms", error)
        }
    }

    private fun elapsedMillis(startedAt: Long): Long =
        (System.nanoTime() - startedAt).coerceAtLeast(0L) / 1_000_000L

    private fun ByteArray.toHex(): String = joinToString(" ") { byte ->
        "%02X".format(byte.toInt() and 0xFF)
    }
}
