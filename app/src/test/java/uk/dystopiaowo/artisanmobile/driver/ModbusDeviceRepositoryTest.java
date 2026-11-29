package uk.dystopiaowo.artisanmobile.driver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import uk.dystopiaowo.artisanmobile.profile.BuiltInDeviceProfiles;
import uk.dystopiaowo.artisanmobile.profile.DeviceProfile;
import uk.dystopiaowo.artisanmobile.protocol.ModbusRtuClient;
import uk.dystopiaowo.artisanmobile.protocol.ModbusRtuExchange;
import uk.dystopiaowo.artisanmobile.protocol.ModbusTimeoutException;

public class ModbusDeviceRepositoryTest {
    @Test
    public void pollsOlomoChannelsInOrderAndAppliesProfileScale() {
        List<Integer> requestedSlaves = new ArrayList<>();
        ModbusRtuExchange exchange = (request, timeoutMs) -> {
            int slave = request[0] & 0xFF;
            requestedSlaves.add(slave);
            return response(slave, slave == 1 ? 253 : 401);
        };
        ModbusDeviceRepository repository = repository(exchange, 1234L);

        ModbusSample sample = repository.pollOnce();

        assertEquals(Arrays.asList(1, 2), requestedSlaves);
        assertEquals(1234L, sample.getTimestampMillis());
        assertEquals(2, sample.getReadings().size());
        assertEquals(Integer.valueOf(253), sample.getReadings().get(0).getRawValue());
        assertEquals(Double.valueOf(25.3), sample.getReadings().get(0).getScaledValue());
        assertEquals(Integer.valueOf(401), sample.getReadings().get(1).getRawValue());
        assertEquals(Double.valueOf(40.1), sample.getReadings().get(1).getScaledValue());
        assertNull(sample.getReadings().get(0).getError());
    }

    @Test
    public void channelTimeoutIsRecordedAndDoesNotPreventNextChannel() {
        List<Integer> requestedSlaves = new ArrayList<>();
        ModbusRtuExchange exchange = (request, timeoutMs) -> {
            int slave = request[0] & 0xFF;
            requestedSlaves.add(slave);
            if (slave == 1) {
                throw new ModbusTimeoutException("slave 1 timed out");
            }
            return response(slave, 300);
        };
        ModbusDeviceRepository repository = repository(exchange, 5678L);

        ModbusSample sample = repository.pollOnce();

        assertEquals(Arrays.asList(1, 2), requestedSlaves);
        assertNull(sample.getReadings().get(0).getRawValue());
        assertNull(sample.getReadings().get(0).getScaledValue());
        assertTrue(sample.getReadings().get(0).getError().contains("timed out"));
        assertEquals(Integer.valueOf(300), sample.getReadings().get(1).getRawValue());
        assertEquals(Double.valueOf(30.0), sample.getReadings().get(1).getScaledValue());
    }

    private static ModbusDeviceRepository repository(ModbusRtuExchange exchange, long timestamp) {
        DeviceProfile profile = BuiltInDeviceProfiles.INSTANCE.getOLOMO();
        return new ModbusDeviceRepository(
                profile,
                new ModbusRtuClient(exchange, profile.getProtocol().getResponseTimeoutMs()),
                () -> timestamp
        );
    }

    private static byte[] response(int slave, int value) {
        byte[] payload = new byte[]{(byte) (value >>> 8), (byte) value};
        byte[] withoutCrc = new byte[]{(byte) slave, 0x03, 0x02, payload[0], payload[1]};
        int crc = uk.dystopiaowo.artisanmobile.protocol.ModbusCrc16.calculate(withoutCrc);
        return new byte[]{
                withoutCrc[0], withoutCrc[1], withoutCrc[2], withoutCrc[3], withoutCrc[4],
                (byte) crc, (byte) (crc >>> 8)
        };
    }
}
