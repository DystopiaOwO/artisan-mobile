package uk.dystopiaowo.artisanmobile.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeoutException;

import org.junit.Test;

public class ModbusRtuTest {
    @Test
    public void crc16MatchesModbusKnownVector() {
        assertEquals(0xCDC5, ModbusCrc16.calculate(bytes("01 03 00 00 00 0A")));
    }

    @Test
    public void encodesReadHoldingRegistersWithoutHardCodedCrc() {
        assertArrayEquals(
                bytes("01 03 10 00 00 01 80 CA"),
                ModbusRtuCodec.encodeReadHoldingRegisters(1, 0x1000, 1)
        );
        assertArrayEquals(
                bytes("02 03 10 00 00 01"),
                Arrays.copyOf(ModbusRtuCodec.encodeReadHoldingRegisters(2, 0x1000, 1), 6)
        );
    }

    @Test
    public void parsesValidUnsignedRegistersIncludingBoundaries() throws Exception {
        ModbusReadHoldingRegistersResponse response = ModbusRtuCodec.parseReadHoldingRegisters(
                frame(1, 0x03, bytes("00 00 FF FF")),
                1,
                2
        );

        assertEquals(1, response.getSlaveId());
        assertEquals(0x03, response.getFunctionCode());
        assertEquals(Arrays.asList(0, 65535), response.getRegisters());
    }

    @Test
    public void clientBuildsRequestAndParsesSingleRegister() {
        final byte[][] capturedRequest = new byte[1][];
        ModbusRtuClient client = new ModbusRtuClient((request, timeoutMs) -> {
            capturedRequest[0] = request;
            assertEquals(400L, timeoutMs);
            return frame(1, 0x03, bytes("00 FD"));
        });

        assertEquals(253, client.readHoldingRegister(1, 0x1000));
        assertArrayEquals(bytes("01 03 10 00 00 01 80 CA"), capturedRequest[0]);
    }

    @Test
    public void rejectsWrongCrc() {
        byte[] response = frame(1, 0x03, bytes("00 FD"));
        response[response.length - 1] ^= 0x01;

        expect(ModbusCrcException.class, () -> ModbusRtuCodec.parseReadHoldingRegisters(response, 1, 1));
    }

    @Test
    public void rejectsWrongSlave() {
        expect(
                ModbusSlaveIdException.class,
                () -> ModbusRtuCodec.parseReadHoldingRegisters(frame(2, 0x03, bytes("00 FD")), 1, 1)
        );
    }

    @Test
    public void rejectsWrongFunction() {
        expect(
                ModbusFunctionCodeException.class,
                () -> ModbusRtuCodec.parseReadHoldingRegisters(frame(1, 0x04, bytes("00 FD")), 1, 1)
        );
    }

    @Test
    public void rejectsWrongByteCount() {
        expect(
                ModbusByteCountException.class,
                () -> ModbusRtuCodec.parseReadHoldingRegisters(frame(1, 0x03, bytes("00 FD 00 01")), 1, 1)
        );
    }

    @Test
    public void rejectsShortFrame() {
        expect(
                ModbusShortFrameException.class,
                () -> ModbusRtuCodec.parseReadHoldingRegisters(bytes("01 03 02 00 FD"), 1, 1)
        );
    }

    @Test
    public void parsesAndRaisesModbusExceptionResponse() throws Exception {
        try {
            ModbusRtuCodec.parseReadHoldingRegisters(exceptionFrame(1, 0x83, 0x02), 1, 1);
            fail("Expected Modbus exception response");
        } catch (ModbusExceptionResponseException error) {
            assertEquals(1, error.getSlaveId());
            assertEquals(0x83, error.getFunctionCode());
            assertEquals(2, error.getExceptionCode());
        }
    }

    @Test
    public void convertsExchangeTimeoutToModbusTimeout() {
        ModbusRtuClient client = new ModbusRtuClient((request, timeoutMs) -> {
            throw new SocketTimeoutException("read timed out");
        });

        expect(ModbusTimeoutException.class, () -> client.readHoldingRegister(1, 0x1000));
    }

    @Test
    public void convertsEmptyResponseAndJavaTimeoutToModbusTimeout() {
        ModbusRtuClient emptyResponseClient = new ModbusRtuClient((request, timeoutMs) -> new byte[0]);
        expect(ModbusTimeoutException.class, () -> emptyResponseClient.readHoldingRegister(1, 0x1000));

        ModbusRtuClient javaTimeoutClient = new ModbusRtuClient((request, timeoutMs) -> {
            throw new TimeoutException("read timed out");
        });
        expect(ModbusTimeoutException.class, () -> javaTimeoutClient.readHoldingRegister(1, 0x1000));
    }

    private static byte[] frame(int slaveId, int functionCode, byte[] payload) {
        byte[] withoutCrc = new byte[3 + payload.length];
        withoutCrc[0] = (byte) slaveId;
        withoutCrc[1] = (byte) functionCode;
        withoutCrc[2] = (byte) payload.length;
        System.arraycopy(payload, 0, withoutCrc, 3, payload.length);
        int crc = ModbusCrc16.calculate(withoutCrc);
        byte[] frame = Arrays.copyOf(withoutCrc, withoutCrc.length + 2);
        frame[frame.length - 2] = (byte) (crc & 0xFF);
        frame[frame.length - 1] = (byte) ((crc >>> 8) & 0xFF);
        return frame;
    }

    private static byte[] exceptionFrame(int slaveId, int functionCode, int exceptionCode) {
        byte[] withoutCrc = new byte[]{(byte) slaveId, (byte) functionCode, (byte) exceptionCode};
        int crc = ModbusCrc16.calculate(withoutCrc);
        return new byte[]{
                withoutCrc[0],
                withoutCrc[1],
                withoutCrc[2],
                (byte) (crc & 0xFF),
                (byte) ((crc >>> 8) & 0xFF)
        };
    }

    private static byte[] bytes(String hex) {
        String[] parts = hex.split(" ");
        byte[] result = new byte[parts.length];
        for (int index = 0; index < parts.length; index++) {
            result[index] = (byte) Integer.parseInt(parts[index], 16);
        }
        return result;
    }

    private static void expect(Class<? extends Throwable> expected, ThrowingRunnable action) {
        try {
            action.run();
            fail("Expected " + expected.getSimpleName());
        } catch (Throwable error) {
            assertTrue("Expected " + expected.getSimpleName() + " but got " + error, expected.isInstance(error));
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
