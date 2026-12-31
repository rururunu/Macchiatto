package app.macchiatto;

import com.google.gson.*;

import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;

final class Payload {
    static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping()
            .serializeNulls().setStrictness(Strictness.STRICT).create();
    static final Pattern TOKENS = Pattern.compile(
            "\"(?:[^\"\\\\]++|\\\\.)*+\"|\\b(?:true|false|null)\\b|-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");
    static final int LIMIT = 1024 * 1024;

    static String pretty(String input) {
        if (input.isBlank()) throw new IllegalArgumentException("Enter a JSON value");
        try {
            return JSON.toJson(JSON.fromJson(input, JsonElement.class));
        } catch (JsonParseException | StackOverflowError e) {
            throw new IllegalArgumentException("Invalid or excessively nested JSON");
        }
    }

    static byte[] encode(String text, String format) {
        byte[] bytes = switch (format) {
            case "JSON" -> {
                pretty(text);
                yield text.getBytes(UTF_8);
            }
            case "Hex" -> HexFormat.of().parseHex(text.replaceAll("\\s", ""));
            case "Base64" -> Base64.getDecoder().decode(text.replaceAll("\\s", ""));
            default -> text.getBytes(UTF_8);
        };
        if (bytes.length > LIMIT) throw new IllegalArgumentException("Payload exceeds 1 MiB");
        return bytes;
    }

    static String decode(byte[] bytes, String format) {
        return switch (format) {
            case "Hex" -> HexFormat.of().formatHex(bytes);
            case "Base64" -> Base64.getEncoder().encodeToString(bytes);
            case "JSON" -> pretty(new String(bytes, UTF_8));
            default -> new String(bytes, UTF_8);
        };
    }

    static boolean binary(String s) {
        return s.indexOf('\0') >= 0 || s.indexOf('\ufffd') >= 0;
    }

    static String diff(byte[] before, byte[] after) {
        JsonElement a = JSON.fromJson(new String(before,UTF_8),JsonElement.class);
        JsonElement b = JSON.fromJson(new String(after,UTF_8),JsonElement.class);
        if (a == null || b == null) throw new IllegalArgumentException("Expected two JSON values");
        var changes = new StringBuilder();
        compare("$", a,b,changes,0);
        return changes.isEmpty() ? "No JSON changes" : changes.toString();
    }

    private static void compare(String path, JsonElement a, JsonElement b, StringBuilder changes, int depth) {
        if (changes.length()>65536 || depth>64) throw new IllegalArgumentException("Diff too large");
        if (a!=null && b!=null && a.isJsonObject() && b.isJsonObject()) {
            var old = a.getAsJsonObject();
            var next = b.getAsJsonObject();
            var names = new java.util.LinkedHashSet<>(old.keySet());
            names.addAll(next.keySet());
            for (String name : names)
                compare(path+"."+name,old.get(name),next.get(name),changes,depth+1);
        } else if (a!=null && b!=null && a.isJsonArray() && b.isJsonArray()) {
            var old = a.getAsJsonArray();
            var next = b.getAsJsonArray();
            for (int i=0;i<Math.max(old.size(),next.size());i++)
                compare(path+"["+i+"]",i<old.size()?old.get(i):null,i<next.size()?next.get(i):null,changes,depth+1);
        } else if (!java.util.Objects.equals(a,b)) {
            changes.append(path).append('\n');
            if (a!=null) changes.append("−  ").append(a).append('\n');
            if (b!=null) changes.append("+  ").append(b).append('\n');
            changes.append('\n');
        }
    }

    static String preview(byte[] bytes) {
        if (bytes.length == 0) return "(empty payload)";
        String s = new String(bytes, 0, Math.min(1024, bytes.length), UTF_8);
        if (binary(s)) return HexFormat.ofDelimiter(" ").formatHex(bytes, 0, Math.min(42, bytes.length))
                + (bytes.length > 42 ? " …" : "");
        if (bytes.length <= 1024 && (s.stripLeading().startsWith("{") || s.stripLeading().startsWith("["))) {
            try {
                s = pretty(s);
            } catch (IllegalArgumentException ignored) {
            }
        }
        String[] parts = s.split("\\R", 9);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(7, parts.length); i++) {
            if (i > 0) out.append('\n');
            String line = parts[i];
            out.append(line.length() > 59 ? line.substring(0, 58) + "…" : line);
        }
        if (parts.length > 7 || bytes.length > 1024) out.append("\n…");
        return out.toString();
    }

    static void validateTopic(String topic, boolean filter) {
        if (topic.isEmpty() || topic.indexOf(0) >= 0 || topic.getBytes(UTF_8).length > 65535)
            throw new IllegalArgumentException("Enter a valid MQTT topic");
        String[] levels = topic.split("/", -1);
        for (int i = 0; i < levels.length; i++) {
            String level = levels[i];
            if (level.contains("#") && !(filter && level.equals("#") && i == levels.length - 1)
                    || level.contains("+") && !(filter && level.equals("+")))
                throw new IllegalArgumentException(filter ? "Invalid wildcard position" : "Choose a concrete publish topic");
        }
    }

    static boolean matches(String filter, String topic) {
        if (filter.isEmpty() || filter.equals(topic)) return true;
        if (topic.startsWith("$") && !filter.startsWith("$")) return false;
        int f = 0, t = 0;
        while (true) {
            int fe = filter.indexOf('/', f), te = topic.indexOf('/', t);
            if (f < filter.length() && filter.charAt(f) == '#') return true;
            if (t > topic.length()) return false;
            int len = (fe < 0 ? filter.length() : fe) - f;
            if (!(len == 1 && filter.charAt(f) == '+') &&
                    (len != (te < 0 ? topic.length() : te) - t || !filter.regionMatches(f, topic, t, len)))
                return false;
            if (fe < 0) return te < 0;
            f = fe + 1;
            t = te < 0 ? topic.length() + 1 : te + 1;
        }
    }
}
