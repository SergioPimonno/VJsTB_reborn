package com.vjstb.ledscheme.devicesnmp;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.snmp4j.*;
import org.snmp4j.mp.*;
import org.snmp4j.smi.*;
import org.snmp4j.transport.DefaultUdpTransportMapping;

/** Real UDP on loopback only: catches accidental writes, false values, pending requests and socket leaks. */
class SnmpGetClientTest {
    static final String A = "1.3.6.1.4.1.319.10.10.30.5.1.3";
    static final String B = "1.3.6.1.4.1.319.10.10.30.5.1.1";
    static final byte[] COMMUNITY = "synthetic-test-secret".getBytes(StandardCharsets.US_ASCII);

    static final class Agent implements AutoCloseable, CommandResponder {
        final DefaultUdpTransportMapping transport;
        final Snmp snmp;
        final AtomicInteger count = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch arrived = new CountDownLatch(1);
        final AtomicBoolean drop = new AtomicBoolean();
        volatile Consumer<PDU> respond = pdu -> {
            for (VariableBinding binding : pdu.getVariableBindings()) binding.setVariable(new Integer32(7));
        };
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
                count.incrementAndGet(); arrived.countDown();
                if (drop.get()) return;
                PDU response = (PDU) event.getPDU().clone(); response.setType(PDU.RESPONSE);
                respond.accept(response);
                event.getMessageDispatcher().returnResponsePdu(event.getMessageProcessingModel(), event.getSecurityModel(),
                        event.getSecurityName(), event.getSecurityLevel(), response, event.getMaxSizeResponsePDU(),
                        event.getStateReference(), new StatusInformation());
                event.setProcessed(true);
            } catch (Throwable problem) { failure.set(problem); arrived.countDown(); }
        }
        public void close() throws IOException { snmp.close(); if (failure.get() != null) throw new AssertionError(failure.get()); }
        SnmpGetClient client(int timeout) { return new SnmpGetClient(endpoint(), COMMUNITY, timeout, Set.of(A, B)); }
    }

    @Test void constructionAndRejectedRequestsDoNotStartTransport() throws Exception {
        try (var client = new SnmpGetClient(new InetSocketAddress(InetAddress.getLoopbackAddress(), 9999), COMMUNITY, 100, Set.of(A))) {
            assertFalse(client.started());
            assertFalse(client.toString().contains(new String(COMMUNITY, StandardCharsets.US_ASCII)));
            assertThrows(IllegalArgumentException.class, () -> client.get(List.of(B)));
            assertThrows(IllegalArgumentException.class, () -> client.get(List.of()));
            assertThrows(IllegalArgumentException.class, () -> client.get(Collections.nCopies(33, A)));
            assertThrows(IllegalArgumentException.class, () -> client.get(List.of(A, A)));
            assertFalse(client.started());
        }
    }

    @Test void preservesUnsigned64ZeroAndNoSuchInstanceOverActualGet() throws Exception {
        try (var agent = new Agent(); var client = agent.client(500)) {
            agent.respond = pdu -> {
                pdu.get(0).setVariable(new Counter64(-1L));
                pdu.get(1).setVariable(new Integer32(0));
            };
            var result = client.get(List.of(A, B));
            assertEquals("18446744073709551615", result.get(A).text());
            assertEquals(SMIConstants.SYNTAX_COUNTER64, result.get(A).syntax());
            assertEquals("0", result.get(B).text());
            assertThrows(UnsupportedOperationException.class, result::clear);
            agent.respond = pdu -> pdu.get(0).setVariable(Null.noSuchInstance);
            var unavailable = client.get(List.of(A)).get(A);
            assertFalse(unavailable.available()); assertNull(unavailable.text());
            assertTrue(unavailable.reason().startsWith("snmp_exception_"));
            assertEquals(2, agent.count.get());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrong_oid", "duplicate_oid", "binding_count", "pdu_error"})
    void rejectsMalformedResponseShapeAndDeviceErrors(String kind) throws Exception {
        try (var agent = new Agent(); var client = agent.client(500)) {
            agent.respond = pdu -> {
                switch (kind) {
                    case "wrong_oid" -> pdu.get(0).setOid(new OID("1.3.6.1.2.1.1.1.0"));
                    case "duplicate_oid" -> pdu.get(1).setOid(new OID(A));
                    case "binding_count" -> pdu.remove(1);
                    case "pdu_error" -> { pdu.setErrorStatus(PDU.genErr); pdu.setErrorIndex(1); }
                }
            };
            IOException error = assertThrows(IOException.class, () -> client.get(List.of(A, B)));
            assertTrue(error.getMessage().startsWith("snmp_"));
            assertNotEquals("snmp_timeout", error.getMessage());
        }
    }

    @Test void timeoutDoesNotRetryAndNextExplicitGetCanRecover() throws Exception {
        try (var agent = new Agent(); var client = agent.client(100)) {
            agent.drop.set(true);
            assertEquals("snmp_timeout", assertThrows(IOException.class, () -> client.get(List.of(A))).getMessage());
            assertEquals(1, agent.count.get());
            agent.drop.set(false);
            assertEquals("7", client.get(List.of(A)).get(A).text());
            assertEquals(2, agent.count.get());
        }
    }

    @Test void interruptionCancelsPendingGetAndConcurrentRequestIsRejected() throws Exception {
        try (var agent = new Agent(); var client = agent.client(5000)) {
            agent.drop.set(true);
            var failure = new AtomicReference<Throwable>();
            Thread worker = new Thread(() -> { try { client.get(List.of(A)); } catch (Throwable error) { failure.set(error); } });
            worker.start();
            try {
                assertTrue(agent.arrived.await(2, TimeUnit.SECONDS));
                assertThrows(IllegalStateException.class, () -> client.get(List.of(B)));
                worker.interrupt(); worker.join(2000);
                assertFalse(worker.isAlive()); assertInstanceOf(InterruptedException.class, failure.get());
                agent.drop.set(false);
                assertEquals("7", client.get(List.of(A)).get(A).text());
            } finally { client.close(); worker.interrupt(); worker.join(2000); }
        }
    }

    @Test void closeCancelsPendingGetAndReleasesBoundUdpPort() throws Exception {
        try (var agent = new Agent(); var client = agent.client(5000)) {
            agent.drop.set(true);
            var failure = new AtomicReference<Throwable>();
            Thread worker = new Thread(() -> { try { client.get(List.of(A)); } catch (Throwable error) { failure.set(error); } });
            worker.start();
            try {
                assertTrue(agent.arrived.await(2, TimeUnit.SECONDS));
                var member = SnmpGetClient.class.getDeclaredField("session"); member.setAccessible(true);
                Snmp session = (Snmp) member.get(client);
                var transport = (DefaultUdpTransportMapping) session.getMessageDispatcher().getTransportMappings().iterator().next();
                int port = transport.getListenAddress().getPort();
                assertTrue(port > 0);
                client.close(); worker.join(2000);
                assertFalse(worker.isAlive()); assertInstanceOf(IOException.class, failure.get());
                assertFalse(client.started()); assertFalse(transport.isListening());
                try (var released = new DatagramSocket(port)) { assertEquals(port, released.getLocalPort()); }
                assertEquals("snmp_closed", assertThrows(IOException.class, () -> client.get(List.of(A))).getMessage());
            } finally { client.close(); worker.interrupt(); worker.join(2000); }
        }
    }

    @Test void unexpectedTypesAndOversizeStringsAreNotConvertedToNumbers() throws Exception {
        try (var agent = new Agent(); var client = agent.client(500)) {
            agent.respond = pdu -> { pdu.get(0).setVariable(new OID("1.3.6.1")); pdu.get(1).setVariable(new OctetString(new byte[4097])); };
            var values = client.get(List.of(A, B));
            assertEquals("unsupported_syntax", values.get(A).reason()); assertNull(values.get(A).text());
            assertEquals("value_too_long", values.get(B).reason()); assertNull(values.get(B).text());
        }
    }

    @Test void invalidConfigurationIsRejectedWithoutNetworking() throws Exception {
        var remote = new InetSocketAddress(InetAddress.getLoopbackAddress(), 9999);
        assertThrows(IllegalArgumentException.class, () -> new SnmpGetClient(remote, new byte[0], 100, Set.of(A)));
        assertThrows(IllegalArgumentException.class, () -> new SnmpGetClient(remote, COMMUNITY, 0, Set.of(A)));
        assertThrows(IllegalArgumentException.class, () -> new SnmpGetClient(remote, COMMUNITY, 5001, Set.of(A)));
        assertThrows(IllegalArgumentException.class, () -> new SnmpGetClient(InetSocketAddress.createUnresolved("example.invalid", 161), COMMUNITY, 100, Set.of(A)));
        assertThrows(IllegalArgumentException.class, () -> new SnmpGetClient(remote, COMMUNITY, 100, Set.of("1.03.6")));
        assertThrows(IllegalArgumentException.class, () -> new SnmpGetClient(remote, COMMUNITY, 100, Set.of("bad")));
        try (var client = new SnmpGetClient(remote, COMMUNITY, 100, Set.of(A))) {
            client.close(); assertThrows(IOException.class, () -> client.get(List.of(A))); assertFalse(client.started());
        }
    }
}
