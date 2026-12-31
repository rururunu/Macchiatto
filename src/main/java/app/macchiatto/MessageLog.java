package app.macchiatto;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** All JDBC access is confined to one worker. The existing bounded ring is the write buffer. */
final class MessageLog implements AutoCloseable {
    private final Path file;
    private final Consumer<String> warning;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("macchiatto-sqlite").daemon(true).factory());
    private final Map<History, Stream> streams = new IdentityHashMap<>();
    private Connection db;
    private String lastError;

    MessageLog(Path file, Consumer<String> warning) {
        this.file = file;
        this.warning = warning;
        worker.scheduleWithFixedDelay(() -> streams.values().forEach(this::sync), 200, 200, TimeUnit.MILLISECONDS);
    }

    private void connect() throws Exception {
        if (db != null) return;
        Files.createDirectories(file.getParent());
        var connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try (var sql = connection.createStatement()) {
            sql.execute("PRAGMA busy_timeout=3000");
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA synchronous=NORMAL");
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS messages (
                        profile TEXT NOT NULL, seq INTEGER NOT NULL, time INTEGER NOT NULL,
                        topic TEXT NOT NULL, source TEXT NOT NULL, body BLOB NOT NULL,
                        qos INTEGER NOT NULL, sent INTEGER NOT NULL, retained INTEGER NOT NULL,
                        dup INTEGER NOT NULL, sender TEXT NOT NULL,
                        PRIMARY KEY(profile, seq)
                    ) WITHOUT ROWID
                    """);
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        db = connection;
    }

    History open(Broker.Profile profile, Runnable onChange) {
        if (profile == null) return new History(onChange);
        var history = new History(onChange, true);
        worker.execute(() -> {
            var stream = new Stream(profile.historyId(), history);
            streams.put(history, stream);
            sync(stream);
        });
        return history;
    }

    void flush(History history) {
        worker.execute(() -> sync(streams.get(history)));
    }

    void detach(History history) {
        worker.execute(() -> sync(streams.remove(history)));
    }

    void delete(String id) {
        worker.execute(() -> {
            try {
                connect();
                try (var sql = db.prepareStatement("DELETE FROM messages WHERE profile=?")) {
                    sql.setString(1, id);
                    sql.executeUpdate();
                }
            } catch (Exception | LinkageError e) { report(e); }
        });
    }

    private void report(Throwable error) {
        String reason = "SQLite · " + Broker.reason(error);
        if (!reason.equals(lastError)) {
            warning.accept(reason);
            System.err.println(reason);
            lastError = reason;
        }
    }

    private void sync(Stream stream) {
        if (stream == null) return;
        try {
            connect();
            if (!stream.loaded) stream.restore(db);
            stream.write(db);
        } catch (Exception | LinkageError e) { report(e); }
    }

    @Override public void close() {
        worker.execute(() -> {
            streams.values().forEach(this::sync);
            streams.clear();
            if (db != null) try { db.close(); } catch (SQLException e) { report(e); }
        });
        worker.close();
    }

    private static final class Stream {
        final String profile;
        final History history;
        final Set<Long> pending = new HashSet<>();
        long cursor = History.CAPACITY, first, offset, revision = -1;
        boolean loaded;

        Stream(String profile, History history) {
            this.profile = profile;
            this.history = history;
        }

        void restore(Connection db) throws SQLException {
            var rows = new ArrayList<History.Message>();
            long bytes = 0, latest = 0;
            try (var sql = db.prepareStatement("""
                    SELECT seq,time,topic,source,body,qos,sent,retained,dup,sender FROM messages
                    WHERE profile=? ORDER BY seq DESC LIMIT ?
                    """)) {
                sql.setString(1, profile);
                sql.setInt(2, History.CAPACITY);
                try (var r = sql.executeQuery()) {
                    while (r.next()) {
                        if (rows.isEmpty()) latest = r.getLong(1);
                        boolean sent = r.getBoolean(7);
                        String sender = !sent ? "Broker" : "You".equals(r.getString(10)) ? "You" : "failedSend";
                        var m = new History.Message(History.CAPACITY - 1L - rows.size(), r.getLong(2),
                                r.getString(3), r.getString(4), r.getBytes(5), r.getInt(6), sent,
                                r.getBoolean(8), r.getBoolean(9), sender);
                        bytes += m.cost();
                        if (bytes > History.BUDGET) break;
                        rows.add(m);
                    }
                }
            }
            offset = latest + 1 - History.CAPACITY;
            first = History.CAPACITY - rows.size();
            history.restore(rows);
            loaded = true;
        }

        void write(Connection db) throws SQLException {
            if (cursor == history.end() && revision == history.revision()) return;
            var delta = history.changes(cursor);
            if (delta.rows().length == 0 && first == delta.first() && pending.isEmpty()) {
                revision = delta.revision();
                return;
            }
            db.setAutoCommit(false);
            var completed = new ArrayList<Long>();
            try {
                if (first < delta.first()) {
                    try (var sql = db.prepareStatement("DELETE FROM messages WHERE profile=? AND seq<?")) {
                        sql.setString(1, profile);
                        sql.setLong(2, delta.first() + offset);
                        sql.executeUpdate();
                    }
                }
                if (!pending.isEmpty()) {
                    try (var sql = db.prepareStatement("UPDATE messages SET sender=? WHERE profile=? AND seq=?")) {
                        for (var id : pending) {
                            var current = history.at(id);
                            if (current != null && current.sender().equals("sending")) continue;
                            completed.add(id);
                            if (current == null) continue;
                            sql.setString(1, current.sender());
                            sql.setString(2, profile);
                            sql.setLong(3, id + offset);
                            sql.addBatch();
                        }
                        sql.executeBatch();
                    }
                }
                if (delta.rows().length > 0) insert(db, delta.rows());
                db.commit();
            } catch (SQLException | RuntimeException e) {
                db.rollback();
                throw e;
            } finally { db.setAutoCommit(true); }
            pending.removeAll(completed);
            for (var row : delta.rows()) if ("sending".equals(row.sender())) pending.add(row.id());
            first = delta.first();
            cursor = delta.end();
            revision = delta.revision();
        }

        private void insert(Connection db, History.Message[] rows) throws SQLException {
            try (var sql = db.prepareStatement("""
                    INSERT INTO messages(profile,seq,time,topic,source,body,qos,sent,retained,dup,sender)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?)
                    """)) {
                int n = 0;
                for (var m : rows) {
                    sql.setString(1, profile);
                    sql.setLong(2, m.id() + offset);
                    sql.setLong(3, m.time());
                    sql.setString(4, m.topic());
                    sql.setString(5, m.source());
                    sql.setBytes(6, m.body());
                    sql.setInt(7, m.qos());
                    sql.setBoolean(8, m.sent());
                    sql.setBoolean(9, m.retain());
                    sql.setBoolean(10, m.duplicate());
                    sql.setString(11, m.sender());
                    sql.addBatch();
                    if (++n % 512 == 0) sql.executeBatch();
                }
                if (n % 512 != 0) sql.executeBatch();
            }
        }
    }
}
