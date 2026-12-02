package com.vjstb.ledscheme.devicecoexadapter;

import com.vjstb.ledscheme.deviceengine.EngineRuntime;
import com.vjstb.ledscheme.devicesnmp.SnmpGetClient;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.snmp4j.*;
import org.snmp4j.mp.*;
import org.snmp4j.smi.*;
import org.snmp4j.transport.DefaultUdpTransportMapping;
import static org.junit.jupiter.api.Assertions.*;

/** Real UDP protocol -> transport -> decoder -> Engine, restricted to loopback synthetic data. */
class CoexLoopbackTest {
    static final byte[] COMMUNITY = "synthetic-coex-read-only".getBytes(StandardCharsets.US_ASCII);
    static final class Agent implements AutoCloseable, CommandResponder {
        final DefaultUdpTransportMapping transport;
        final Snmp snmp;
        final Map<String, SnmpGetClient.Value> values = new CoexAdapterFactoryTest.Fake(2).values;
        final AtomicInteger count = new AtomicInteger(), clientPort = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch arrived = new CountDownLatch(1);
        final AtomicBoolean drop = new AtomicBoolean();
        Agent() throws IOException {
            transport = new DefaultUdpTransportMapping(new UdpAddress(InetAddress.getLoopbackAddress(), 0));
            snmp = new Snmp(transport); snmp.addCommandResponder(this); snmp.listen();
        }
        InetSocketAddress endpoint() { var a = transport.getListenAddress(); return new InetSocketAddress(a.getInetAddress(), a.getPort()); }
        public <T extends Address> void processPdu(CommandResponderEvent<T> event) {
            try {
                assertEquals(PDU.GET, event.getPDU().getType());
                assertEquals(SnmpConstants.version2c, event.getMessageProcessingModel());
                assertArrayEquals(COMMUNITY, event.getSecurityName());
                assertTrue(event.getPDU().size() <= 32);
                clientPort.set(((UdpAddress) event.getPeerAddress()).getPort()); count.incrementAndGet(); arrived.countDown();
                if (drop.get()) return;
                PDU response = (PDU) event.getPDU().clone(); response.setType(PDU.RESPONSE);
                for (VariableBinding binding : response.getVariableBindings()) {
                    String oid = binding.getOid().toDottedString(); assertTrue(CoexAdapterFactory.allowedOids().contains(oid));
                    var value = values.get(oid); assertNotNull(value);
                    Variable encoded = switch (value.syntax()) {
                        case SMIConstants.SYNTAX_OCTET_STRING -> new OctetString(value.text());
                        case SMIConstants.SYNTAX_COUNTER64 -> new Counter64(Long.parseUnsignedLong(value.text()));
                        default -> new Integer32(Integer.parseInt(value.text()));
                    };
                    binding.setVariable(encoded);
                }
                event.getMessageDispatcher().returnResponsePdu(event.getMessageProcessingModel(), event.getSecurityModel(),
                        event.getSecurityName(), event.getSecurityLevel(), response, event.getMaxSizeResponsePDU(), event.getStateReference(), new StatusInformation());
                event.setProcessed(true);
            } catch (Throwable problem) { failure.set(problem); arrived.countDown(); }
        }
        public void close() throws IOException { snmp.close(); if (failure.get() != null) throw new AssertionError(failure.get()); }
        void assertClientPortReleased() throws Exception {
            assertTrue(clientPort.get() > 0);
            try (var socket = new DatagramSocket(null)) {
                socket.setReuseAddress(false); socket.bind(new InetSocketAddress(clientPort.get()));
            }
        }
    }
    @SuppressWarnings("unchecked")
    @Test void actualUdpGetReachesEngineCacheAndStopReleasesPort() throws Exception {
        try (var agent = new Agent(); var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 60_000, 2000)) {
            agent.values.put(CoexAdapterFactoryTest.OUTPUT + ".3", CoexAdapterFactoryTest.counter("18446744073709551615"));
            var suppliedSecret = new AtomicReference<byte[]>();
            var connector = CoexAdapterFactory.snmp(agent.endpoint(), () -> { var copy = COMMUNITY.clone(); suppliedSecret.set(copy); return copy; }, 200);
            var factory = new CoexAdapterFactory(CoexAdapterFactoryTest.configuration(), connector);
            assertEquals(0, agent.count.get());
            var ready = new CountDownLatch(1);
            engine.subscribe(() -> { if (!((List<?>) engine.snapshot().get("devices")).isEmpty()) ready.countDown(); });
            engine.start(factory); assertTrue(ready.await(3, TimeUnit.SECONDS));
            var devices = (List<Map<String, Object>>) engine.snapshot().get("devices");
            var fields = (Map<String, Map<String, Object>>) devices.getFirst().get("fields");
            assertEquals("down", fields.get("slot.1.port.2.link").get("value"));
            assertEquals("observed", fields.get("slot.1.port.2.link").get("quality"));
            assertEquals("unknown", fields.get("slot.1.port.2.backupReady").get("quality"));
            assertEquals("fixture", devices.getFirst().get("identityQuality"));
            assertArrayEquals(new byte[COMMUNITY.length], suppliedSecret.get());
            assertEquals(4, agent.count.get());
            engine.stop(); assertEquals("READY_IDLE", engine.status().get("state")); agent.assertClientPortReleased();
        }
    }
    @Test void stoppingPendingUdpGetCancelsBeforeRetryAndReleasesPort() throws Exception {
        try (var agent = new Agent(); var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 60_000, 2000)) {
            agent.drop.set(true);
            var factory = new CoexAdapterFactory(CoexAdapterFactoryTest.configuration(), CoexAdapterFactory.snmp(agent.endpoint(), () -> COMMUNITY.clone(), 200));
            engine.start(factory); assertTrue(agent.arrived.await(2, TimeUnit.SECONDS));
            engine.stop(); assertEquals("READY_IDLE", engine.status().get("state"));
            assertEquals(1, agent.count.get()); agent.assertClientPortReleased();
        }
    }
    @SuppressWarnings("unchecked")
    @Test void udpTimeoutMakesCachedValuesStaleAndRecoveryRefreshesThem() throws Exception {
        try (var agent = new Agent(); var engine = new EngineRuntime(Clock.systemUTC(), System::nanoTime, 30, 2000)) {
            var ready = new CountDownLatch(1); var failed = new CountDownLatch(1); var recovered = new CountDownLatch(1);
            var sawFailure = new AtomicBoolean();
            engine.subscribe(() -> {
                var devices = (List<Map<String, Object>>) engine.snapshot().get("devices");
                if (devices.isEmpty()) return;
                String state = devices.getFirst().get("connection").toString();
                if (state.equals("offline")) { sawFailure.set(true); failed.countDown(); }
                if (state.equals("connected")) { ready.countDown(); if (sawFailure.get()) recovered.countDown(); }
            });
            engine.start(new CoexAdapterFactory(CoexAdapterFactoryTest.configuration(), CoexAdapterFactory.snmp(agent.endpoint(), () -> COMMUNITY.clone(), 100)));
            assertTrue(ready.await(2, TimeUnit.SECONDS)); agent.drop.set(true); assertTrue(failed.await(2, TimeUnit.SECONDS));
            var oldDevice = ((List<Map<String, Object>>) engine.snapshot().get("devices")).getFirst();
            var oldFields = (Map<String, Map<String, Object>>) oldDevice.get("fields");
            assertEquals("stale", oldFields.get("slot.1.port.1.link").get("quality"));
            assertEquals("unknown", oldFields.get("slot.1.port.1.backupReady").get("quality"));
            agent.drop.set(false); assertTrue(recovered.await(2, TimeUnit.SECONDS));
            var newDevice = ((List<Map<String, Object>>) engine.snapshot().get("devices")).getFirst();
            var newFields = (Map<String, Map<String, Object>>) newDevice.get("fields");
            assertEquals("observed", newFields.get("slot.1.port.1.link").get("quality"));
            engine.stop(); agent.assertClientPortReleased();
        }
    }
}
