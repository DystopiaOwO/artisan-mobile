package uk.dystopiaowo.artisanmobile.driver

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.dystopiaowo.artisanmobile.profile.BuiltInDeviceProfiles
import uk.dystopiaowo.artisanmobile.protocol.ModbusCrc16
import uk.dystopiaowo.artisanmobile.protocol.ModbusRtuClient
import uk.dystopiaowo.artisanmobile.protocol.ModbusRtuExchange

class ModbusPollingSessionTest {
    @Test
    fun listenerFailureDoesNotSilentlyCancelFuturePolls() {
        val profile = BuiltInDeviceProfiles.OLOMO.copy(pollingIntervalMs = 5)
        val exchange = ModbusRtuExchange { request, _ ->
            val data = byteArrayOf(request[0], 3, 2, 0, 100)
            val crc = ModbusCrc16.calculate(data)
            data + byteArrayOf(crc.toByte(), (crc shr 8).toByte())
        }
        val repository = ModbusDeviceRepository(profile, ModbusRtuClient(exchange, 400))
        val samples = AtomicInteger()
        val failures = AtomicInteger()
        val recovered = CountDownLatch(1)
        ModbusPollingSession(repository).use { polling ->
            polling.start(ModbusSampleListener {
                if (samples.incrementAndGet() == 1) error("listener failed")
                recovered.countDown()
            }) { failures.incrementAndGet() }
            assertTrue(recovered.await(3, TimeUnit.SECONDS))
        }
        assertEquals(1, failures.get())
        assertTrue(samples.get() >= 2)
    }
}
