package app.macchiatto;

import io.github.rururunu.mqttmacchiatto.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Network operations run outside the UI thread. One instance per connection generation.
 */
final class Broker implements AutoCloseable {
    record Profile(String name, String endpoint, String clientId, String username, String protocol,
                   boolean clean, LinkedHashMap<String, Integer> filters, String historyId) {
        Profile(String name, String endpoint, String clientId, String username, String protocol,
                boolean clean, LinkedHashMap<String, Integer> filters) {
            this(name, endpoint, clientId, username, protocol, clean, filters, java.util.UUID.randomUUID().toString());
        }

        Profile withHistoryId(String id) {
            return new Profile(name, endpoint, clientId, username, protocol, clean, filters, id);
        }

        static Profile local() {
            return new Profile("Local Broker", "tcp://127.0.0.1:1883", "", "", "3.1.1", true, new LinkedHashMap<>());
        }
    }

    private final ExecutorService control = Executors.newSingleThreadExecutor(
            Thread.ofVirtual().name("mqtt-control").factory());
    private final Map<String, MqttSubscription> active = new ConcurrentHashMap<>();
    private final Map<String, LongAdder> counts = new ConcurrentHashMap<>();
    private final History history;
    private volatile MqttSession session;
    private volatile boolean closed;
    volatile String problem = "";
    volatile String status = "Connecting…";
    volatile double ackMillis = -1;
    private final LongAdder ackNanos = new LongAdder();
    private final LongAdder acknowledgements = new LongAdder();

    double meanAckMillis() {
        long n = acknowledgements.sum();
        return n == 0 ? -1 : ackNanos.sum() / (n * 1e6);
    }

    Broker(History history) {
        this.history = history;
    }

    void open(Profile profile, String password) {
        var initial = new LinkedHashMap<>(profile.filters);
        control.execute(() -> {
            try {
                var config = MqttConfig.builder(profile.endpoint)
                        .protocol(switch (profile.protocol) {
                            case "5.0" -> MqttProtocol.MQTT_5;
                            case "3.1" -> MqttProtocol.MQTT_3_1;
                            default -> MqttProtocol.MQTT_3_1_1;
                        })
                        .cleanSession(profile.clean)
                        .connectTimeoutMillis(5000).maxPacketBytes(2 << 20)
                        .reconnect(new ReconnectPolicy(400, 4000, 2, 4))
                        .events(new MqttEvents() {
                            @Override
                            public void connected() {
                                status = "Connected";
                            }

                            @Override
                            public void disconnected(Throwable cause) {
                                status = "Disconnected";
                            }

                            @Override
                            public void reconnecting(MqttLink link) {
                                status = "Retrying · " + link.attempt();
                            }

                            @Override
                            public void listenerThrew(Throwable cause) {
                                problem = reason(cause);
                            }
                        });
                if (!profile.clientId.isBlank()) config.clientId(profile.clientId);
                if (!profile.username.isEmpty()) config.username(profile.username);
                if (!password.isEmpty()) config.password(password);
                MqttSession s = MqttSession.connect(config.build());
                session = s;
                if (closed) {
                    s.close();
                    return;
                }
                status = "Connected";
                for (var entry : initial.entrySet()) {
                    if (closed) break;
                    try {
                        attach(entry.getKey(), entry.getValue());
                    } catch (Exception e) {
                        problem = entry.getKey() + " · " + reason(e);
                    }
                }
            } catch (Exception e) {
                status = "Failed";
                problem = reason(e);
            }
        });
    }

    String state() {
        var s = session;
        if (s != null && s.link().state() == MqttLinkState.FAILED) {
            if (problem.isEmpty()) problem = Objects.toString(s.link().cause(), "Connection failed");
            return "Failed";
        }
        return status;
    }

    boolean online() {
        return !closed && session != null && session.connected();
    }

    boolean subscribed(String filter) {
        return active.containsKey(filter);
    }

    long count(String filter) {
        LongAdder counter = counts.get(filter);
        return counter == null ? 0 : counter.sum();
    }

    private void attach(String filter, int qos) {
        LongAdder counter = counts.computeIfAbsent(filter, k -> new LongAdder());
        var sub = session.subscribe(filter, MqttQos.fromWire(qos), (topic, body, level, retained, dup) -> {
            if (closed) return;
            history.add(System.currentTimeMillis(), topic, filter, body, level.wire(), false, retained, dup, "Broker");
            counter.increment();
        });
        active.put(filter, sub);
    }

    private void detach(String filter) {
        var existing = active.get(filter);
        if (existing != null) {
            existing.close();
            active.remove(filter);
        }
    }

    void change(String filter, Integer qos, Consumer<String> result) {
        change(filter, qos, null, null, result);
    }

    // Serialize both halves of an edit on the connection's control thread.
    void change(String filter, Integer qos, String previous, Integer previousQos, Consumer<String> result) {
        control.execute(() -> {
            try {
                if (!online()) throw new IllegalStateException("Broker offline");
                if (qos == null) {
                    detach(filter);
                } else if (previous == null) {
                    if (!active.containsKey(filter)) attach(filter, qos);
                } else if (previous.equals(filter)) {
                    if (!qos.equals(previousQos) || !active.containsKey(filter)) {
                        boolean restore = active.containsKey(filter);
                        detach(filter);
                        try {
                            attach(filter, qos);
                        } catch (Exception failure) {
                            if (restore) attach(filter, previousQos);
                            throw failure;
                        }
                    }
                } else {
                    attach(filter, qos);
                    try {
                        detach(previous);
                    } catch (Exception failure) {
                        detach(filter);
                        throw failure;
                    }
                }
            } catch (Exception failure) {
                result.accept(reason(failure));
                return;
            }
            result.accept(null);
        });
    }

    CompletableFuture<Void> publish(String topic, byte[] payload, int qos, boolean retain) {
        if (!online()) return CompletableFuture.failedFuture(new IllegalStateException("Broker offline"));
        long start = System.nanoTime();
        return session.publish(topic, payload, MqttQos.fromWire(qos), retain)
                .orTimeout(15, TimeUnit.SECONDS).thenRun(() -> {
                    long elapsed = System.nanoTime() - start;
                    ackMillis = elapsed / 1e6;
                    if (qos > 0) {
                        ackNanos.add(elapsed);
                        acknowledgements.increment();
                    }
                });
    }

    static String reason(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        if (t instanceof TimeoutException) return "Timed out · delivery unknown";
        return Objects.toString(t.getMessage(), t.getClass().getSimpleName()).lines().findFirst().orElse("Error");
    }

    @Override
    public void close() {
        closed = true;
        control.shutdownNow();
        var s = session;
        // A non-daemon closer allows DISCONNECT to be written when the last window exits.
        if (s != null) Thread.ofPlatform().name("mqtt-close").daemon(false).start(s::close);
    }
}
