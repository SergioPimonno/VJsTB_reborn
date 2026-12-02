package com.vjstb.ledscheme.devicesnmp;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.snmp4j.*;
import org.snmp4j.event.*;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.*;
import org.snmp4j.transport.DefaultUdpTransportMapping;

/**
 * Explicit, lazy SNMPv2c GET transport. No scan, SET, trap listener or automatic retry.
 * Engine owns retry/backoff and freshness. A client admits one in-flight request;
 * interruption or close cancels it. Constructing/inspecting a client opens no socket.
 * Community bytes are supplied by the caller, never defaulted or included in diagnostics.
 */
public final class SnmpGetClient implements AutoCloseable {
    public record Value(int syntax, String text, String reason) {
        public boolean available() { return text != null; }
    }
    private record Pending(PDU pdu, ResponseListener listener, CompletableFuture<ResponseEvent<?>> future) {}
    private final Object lock = new Object();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final CommunityTarget<UdpAddress> target;
    private final Set<String> allowed;
    private final int timeoutMs;
    private Snmp session;
    private Pending pending;
    private boolean closed;

    public SnmpGetClient(InetSocketAddress remote, byte[] community, int timeoutMs, Set<String> allowedOids) {
        Objects.requireNonNull(remote); Objects.requireNonNull(community); Objects.requireNonNull(allowedOids);
        if (remote.isUnresolved() || remote.getPort() < 1 || remote.getAddress().isAnyLocalAddress()
                || remote.getAddress().isMulticastAddress()) throw new IllegalArgumentException("Explicit unicast endpoint required");
        if (community.length == 0 || community.length > 255) throw new IllegalArgumentException("Explicit community required");
        if (timeoutMs < 50 || timeoutMs > 5000) throw new IllegalArgumentException("Timeout must be 50..5000 ms");
        if (allowedOids.isEmpty() || allowedOids.size() > 512) throw new IllegalArgumentException("Bounded OID allowlist required");
        allowedOids.forEach(SnmpGetClient::oid);
        this.allowed = Set.copyOf(allowedOids); this.timeoutMs = timeoutMs;
        target = new CommunityTarget<>(new UdpAddress(remote.getAddress(), remote.getPort()), new OctetString(community.clone()));
        target.setVersion(SnmpConstants.version2c); target.setRetries(0); target.setTimeout(timeoutMs);
        target.setMaxSizeRequestPDU(16384);
    }

    /** Exact allowlisted OIDs only, 1..32 per request. No implicit walk or instance suffix. */
    public Map<String, Value> get(List<String> requested) throws IOException, InterruptedException {
        Objects.requireNonNull(requested);
        List<String> oids = List.copyOf(requested);
        if (oids.isEmpty() || oids.size() > 32 || new HashSet<>(oids).size() != oids.size()
                || !allowed.containsAll(oids)) throw new IllegalArgumentException("Request outside bounded OID allowlist");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("SNMP request interrupted");
        if (!busy.compareAndSet(false, true)) throw new IllegalStateException("SNMP request already in flight");
        Pending request = null;
        Snmp active = null;
        try {
            PDU pdu = new PDU(); pdu.setType(PDU.GET);
            for (String id : oids) pdu.add(new VariableBinding(oid(id)));
            var future = new CompletableFuture<ResponseEvent<?>>();
            synchronized (lock) {
                requireOpen();
                active = session();
                final Snmp owner = active;
                ResponseListener listener = new ResponseListener() {
                    public <A extends Address> void onResponse(ResponseEvent<A> event) {
                        owner.cancel(event.getRequest(), this);
                        future.complete(event);
                    }
                };
                request = new Pending(pdu, listener, future); pending = request;
                active.get(pdu, target, null, listener);
            }
            ResponseEvent<?> response;
            try { response = future.get(timeoutMs + 500L, TimeUnit.MILLISECONDS); }
            catch (TimeoutException failure) { throw new IOException("snmp_timeout"); }
            catch (ExecutionException | CancellationException failure) { throw new IOException("snmp_closed"); }
            if (response.getError() != null) throw new IOException("snmp_transport_error");
            if (response.getResponse() == null) throw new IOException("snmp_timeout");
            Map<String, Value> values = decode(response, oids);
            synchronized (lock) { requireOpen(); }
            return values;
        } finally {
            synchronized (lock) {
                if (request != null) {
                    active.cancel(request.pdu(), request.listener());
                    if (pending == request) pending = null;
                }
            }
            busy.set(false);
        }
    }

    private Map<String, Value> decode(ResponseEvent<?> event, List<String> oids) throws IOException {
        if (!target.getAddress().equals(event.getPeerAddress())) throw new IOException("snmp_unexpected_peer");
        PDU response = event.getResponse();
        if (response.getType() != PDU.RESPONSE) throw new IOException("snmp_unexpected_pdu");
        if (response.getErrorStatus() != PDU.noError) throw new IOException("snmp_error_" + response.getErrorStatus());
        if (response.size() != oids.size()) throw new IOException("snmp_binding_count");
        var result = new LinkedHashMap<String, Value>();
        for (VariableBinding binding : response.getVariableBindings()) {
            String id = binding.getOid().toDottedString();
            if (!oids.contains(id) || result.containsKey(id)) throw new IOException("snmp_unexpected_oid");
            Variable value = binding.getVariable();
            String text = null, reason = "";
            if (binding.isException()) reason = "snmp_exception_" + value.getSyntax();
            else if (value instanceof Counter64 || value instanceof Integer32 || value instanceof UnsignedInteger32)
                text = value.toString(); // SNMP4J Counter64 explicitly formats the full unsigned range.
            else if (value instanceof OctetString bytes) {
                if (bytes.length() <= 4096) text = bytes.toString(); else reason = "value_too_long";
            } else reason = "unsupported_syntax";
            result.put(id, new Value(value.getSyntax(), text, reason));
        }
        return Collections.unmodifiableMap(result);
    }

    private Snmp session() throws IOException {
        if (session == null) {
            var transport = new DefaultUdpTransportMapping();
            transport.setMaxInboundMessageSize(16384);
            Snmp created = new Snmp(transport);
            try { created.listen(); session = created; }
            catch (IOException | RuntimeException failure) {
                try { created.close(); } catch (IOException closing) { failure.addSuppressed(closing); }
                throw failure;
            }
        }
        return session;
    }
    private static OID oid(String value) {
        if (value == null || value.length() > 512 || !value.matches("[0-2](\\.[0-9]+){1,127}"))
            throw new IllegalArgumentException("Invalid numeric OID");
        OID oid = new OID(value);
        if (!oid.isValid() || !oid.toDottedString().equals(value)) throw new IllegalArgumentException("Noncanonical OID");
        return oid;
    }
    private void requireOpen() throws IOException { if (closed) throw new IOException("snmp_closed"); }
    public boolean started() { synchronized (lock) { return session != null && !closed; } }
    @Override public String toString() { return "SnmpGetClient[started=" + started() + "]"; }

    @Override public void close() throws IOException {
        Snmp closing;
        synchronized (lock) {
            if (closed) return;
            closed = true; closing = session;
            if (pending != null) pending.future().completeExceptionally(new IOException("snmp_closed"));
        }
        try { if (closing != null) closing.close(); }
        finally { synchronized (lock) { target.getCommunity().setValue(new byte[0]); } }
    }
}
