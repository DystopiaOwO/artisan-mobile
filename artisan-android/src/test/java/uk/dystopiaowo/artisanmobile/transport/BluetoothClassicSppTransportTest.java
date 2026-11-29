package uk.dystopiaowo.artisanmobile.transport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Executor;

import org.junit.Test;

public class BluetoothClassicSppTransportTest {
    private static final Executor DIRECT_EXECUTOR = Runnable::run;

    @Test
    public void connectIsIdempotentAndDoesNotCreateDuplicateSockets() {
        FakeSocketFactory factory = new FakeSocketFactory();
        BluetoothClassicSppTransport transport = new BluetoothClassicSppTransport(factory, DIRECT_EXECUTOR);

        transport.connect();
        transport.connect();

        assertEquals(SppConnectionState.CONNECTED, transport.snapshot().getState());
        assertEquals(1, factory.createdCount);
        assertEquals(1, factory.socket.connectCount);
    }

    @Test
    public void disconnectClosesSocketAndReturnsToDisconnected() {
        FakeSocketFactory factory = new FakeSocketFactory();
        BluetoothClassicSppTransport transport = new BluetoothClassicSppTransport(factory, DIRECT_EXECUTOR);

        transport.connect();
        transport.disconnect();

        assertEquals(SppConnectionState.DISCONNECTED, transport.snapshot().getState());
        assertTrue(factory.socket.closed);
    }

    @Test
    public void reconnectCreatesOneNewSocketAfterDisconnect() {
        FakeSocketFactory factory = new FakeSocketFactory();
        BluetoothClassicSppTransport transport = new BluetoothClassicSppTransport(factory, DIRECT_EXECUTOR);

        transport.connect();
        transport.reconnect();

        assertEquals(SppConnectionState.CONNECTED, transport.snapshot().getState());
        assertEquals(2, factory.createdCount);
        assertEquals(1, factory.sockets[0].connectCount);
        assertEquals(1, factory.sockets[1].connectCount);
    }

    @Test
    public void connectionFailureIsRecordedAsError() {
        FakeSocketFactory factory = new FakeSocketFactory();
        factory.failOnConnect = true;
        final Exception[] reportedError = new Exception[1];
        BluetoothClassicSppTransport transport = new BluetoothClassicSppTransport(
                factory,
                DIRECT_EXECUTOR,
                error -> reportedError[0] = error
        );

        transport.connect();

        assertEquals(SppConnectionState.ERROR, transport.snapshot().getState());
        assertEquals("connect failed", transport.snapshot().getLastError());
        assertSame(factory.socket.failure, reportedError[0]);
    }

    private static final class FakeSocketFactory implements SppSocketFactory {
        private final FakeSocket[] sockets = new FakeSocket[2];
        private int createdCount;
        private boolean failOnConnect;
        private FakeSocket socket;

        @Override
        public SppSocket create() {
            socket = new FakeSocket(failOnConnect);
            sockets[createdCount++] = socket;
            return socket;
        }
    }

    private static final class FakeSocket implements SppSocket {
        private final boolean failOnConnect;
        private int connectCount;
        private boolean closed;
        private IllegalStateException failure;

        private FakeSocket(boolean failOnConnect) {
            this.failOnConnect = failOnConnect;
        }

        @Override
        public void connect() {
            connectCount++;
            if (failOnConnect) {
                failure = new IllegalStateException("connect failed");
                throw failure;
            }
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public InputStream inputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public OutputStream outputStream() {
            return new ByteArrayOutputStream();
        }
    }
}
