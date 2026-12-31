package app.macchiatto;

import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static java.nio.charset.StandardCharsets.UTF_8;

final class Workspace {
    private final Path brokersFile;
    private final Path templatesFile;
    final MessageLog messages;
    final List<Broker.Profile> profiles = new ArrayList<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    volatile String warning;

    Workspace() {
        this(Path.of(System.getProperty("user.home"), ".macchiatto"));
    }

    Workspace(Path directory) {
        messages = new MessageLog(directory.resolve("messages.sqlite"), error -> warning = error);
        brokersFile = directory.resolve("brokers.json");
        templatesFile = directory.resolve("templates.json");
        try {
            if (Files.exists(brokersFile)) {
                List<Broker.Profile> saved = Payload.JSON.fromJson(Files.readString(brokersFile),
                        new TypeToken<List<Broker.Profile>>() {
                        });
                if (saved != null) {
                    var ids = new java.util.HashSet<String>();
                    boolean migrated = false;
                    for (var profile : saved) {
                        String id = profile.historyId();
                        if (id == null || id.isBlank() || !ids.add(id)) {
                            id = java.util.UUID.randomUUID().toString();
                            ids.add(id);
                            profile = profile.withHistoryId(id);
                            migrated = true;
                        }
                        profiles.add(profile);
                    }
                    if (migrated) save();
                }
            }
        } catch (Exception e) {
            warning = "Cannot read profiles · " + Broker.reason(e);
        }

    }

    void save() {
        write(brokersFile, Payload.JSON.toJson(profiles));
    }

    String readTemplates() throws IOException {
        return Files.exists(templatesFile) ? Files.readString(templatesFile) : "[]";
    }

    void saveTemplates(String json) {
        write(templatesFile, json);
    }

    private void write(Path path, String body) {
        writer.execute(() -> {
            try {
                Files.createDirectories(path.getParent());
                Path tmp = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
                Files.writeString(tmp, body, UTF_8);
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                warning = path.getFileName() + " · " + Broker.reason(e);
            }
        });
    }
    void close() {
        messages.close();
        writer.shutdown();
        try {
            if (!writer.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS))
                warning = "Pending workspace writes";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void export(Path file, List<History.Message> rows) throws IOException {
        var gson = new com.google.gson.Gson();
        try (var out = Files.newBufferedWriter(file, UTF_8)) {
            for (var m : rows) {
                var obj = new com.google.gson.JsonObject();
                obj.addProperty("time", m.time());
                obj.addProperty("topic", m.topic());
                obj.addProperty("direction", m.sent() ? "published" : "received");
                obj.addProperty("qos", m.qos());
                obj.addProperty("retained", m.retain());
                obj.addProperty("duplicate", m.duplicate());
                obj.addProperty("payloadBase64", Base64.getEncoder().encodeToString(m.body()));
                out.write(gson.toJson(obj));
                out.newLine();
            }
        }
    }
}
