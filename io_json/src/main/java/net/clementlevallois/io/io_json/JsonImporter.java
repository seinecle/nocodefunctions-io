package net.clementlevallois.io.io_json;

import com.sigpwned.chardet4j.Chardet;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import jakarta.json.JsonWriterFactory;
import jakarta.json.stream.JsonGenerator;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParsingException;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.IntStream;
import java.util.List;
import java.util.Map;
import static java.util.stream.Collectors.toList;

/**
 *
 * @author LEVALLOIS
 */
public class JsonImporter {
    
    public static void main(String[] args) throws IOException {

        Path testFile = Path.of("C:\\Users\\levallois\\OneDrive - Aescra Emlyon Business School\\Bureau\\tests\\import\\text key.json");
        byte[] readAllBytes = Files.readAllBytes(testFile);
        String importJsonFileToSimpleLines = new JsonImporter().importJsonFileToSimpleLines(readAllBytes, "text");
        System.out.println("values: " + importJsonFileToSimpleLines);
    }

    public String importJsonFileToSimpleLines(byte[] bytes, String jsonKey) {
        ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(bytes);
        StringBuilder sb = new StringBuilder();
        try {
            List<String> txtLines;
            String jsonAsOneStringOnOneLine;
            Reader chars = Chardet.decode(byteArrayInputStream, StandardCharsets.UTF_8);
            try (BufferedReader br = new BufferedReader(chars)) {
                txtLines = br.lines().collect(toList());
            }
            // if the json file is made of one json object or array cut in many lines, assemble these lines into one unique big String
            if (txtLines.size() > 1 && !txtLines.get(1).isBlank()) {
                StringBuilder sbTemp = new StringBuilder();
                for (String line : txtLines) {
                    sbTemp.append(line);
                }
                jsonAsOneStringOnOneLine = sbTemp.toString();
            } // otherwise, the file is made of one line and this is what we need
            else {
                jsonAsOneStringOnOneLine = txtLines.get(0);
            }
            try {
                JsonValue value = Json.createReader(new StringReader(jsonAsOneStringOnOneLine)).read();
                traverse(value, "", jsonKey, sb); // Start traversal with an empty prefix for the root
            } catch (JsonParsingException e) {
                return "{}";
            }

        } catch (IOException ex) {
            System.out.println("exception: " + ex.getMessage());
        }
        return sb.toString();
    }

    // FileChannel locks coordinate processes. Same-JVM contenders must wait before taking one.
    private static final Object[] APPEND_LOCKS = IntStream.range(0, 64)
            .mapToObj(index -> new Object()).toArray();

    /** Appends one JSON value atomically, retaining the existing array if parsing or writing fails. */
    public void appendToPersistedJsonArray(byte[] jsonObjectOrArrayAsBytes, Path jsonArrayPersistedAsFile)
            throws IOException {
        JsonValue value;
        InputStream input = new ByteArrayInputStream(jsonObjectOrArrayAsBytes);
        // A single ASCII digit is valid JSON but too short for the provider's encoding detection.
        try (JsonReader reader = jsonObjectOrArrayAsBytes.length == 1
                ? Json.createReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                : Json.createReader(input)) {
            value = reader.readValue();
        }
        Path absolute = jsonArrayPersistedAsFile.toAbsolutePath();
        Path target = Files.exists(absolute) ? absolute.toRealPath()
                : absolute.getParent().toRealPath().resolve(absolute.getFileName());
        Path lockFile = target.resolveSibling("." + target.getFileName() + ".append.lock");
        synchronized (APPEND_LOCKS[Math.floorMod(target.hashCode(), APPEND_LOCKS.length)]) {
            // Keep the sidecar inode stable across atomic replacements and waiting writers.
            try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock lock = channel.lock()) {
                appendWhileLocked(target, value);
            }
        }
    }

    private static void appendWhileLocked(Path target, JsonValue value) throws IOException {
        JsonArrayBuilder array = Json.createArrayBuilder();
        if (Files.exists(target) && Files.size(target) > 0) {
            try (InputStream input = Files.newInputStream(target); JsonParser parser = Json.createParser(input)) {
                if (!parser.hasNext() || parser.next() != JsonParser.Event.START_ARRAY) {
                    throw new IOException("Expected a JSON array in " + target);
                }
                array = Json.createArrayBuilder(parser.getArray());
                if (parser.hasNext()) {
                    throw new IOException("Unexpected data after JSON array in " + target);
                }
            } catch (JsonException ex) {
                throw new IOException("Cannot append to invalid JSON array: " + target, ex);
            }
        }
        array.add(value);
        Path parent = target.getParent();
        boolean posix = Files.getFileAttributeView(parent, PosixFileAttributeView.class) != null;
        Path temporary = posix && Files.notExists(target)
                ? Files.createTempFile(parent, ".json-append-", ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-rw-rw-")))
                : Files.createTempFile(parent, ".json-append-", ".tmp");
        try {
            JsonWriterFactory factory = Json.createWriterFactory(Map.of(JsonGenerator.PRETTY_PRINTING, true));
            try (OutputStream output = Files.newOutputStream(temporary); JsonWriter writer = factory.createWriter(output)) {
                writer.writeArray(array.build());
            }
            if (posix && Files.exists(target)) {
                Files.setPosixFilePermissions(temporary, Files.getPosixFilePermissions(target));
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void traverse(JsonValue jsonValue, String key, String TARGET_KEY, StringBuilder foundValues) {
        switch (jsonValue.getValueType()) {
            case OBJECT -> {
                JsonObject obj = jsonValue.asJsonObject();
                obj.keySet().forEach(k -> traverse(obj.get(k), key.isEmpty() ? k : key + "." + k, TARGET_KEY, foundValues));
            }
            case ARRAY -> {
                JsonArray array = jsonValue.asJsonArray();
                for (int i = 0; i < array.size(); i++) {
                    traverse(array.get(i), key + "[" + i + "]", TARGET_KEY, foundValues);
                }
            }
            case STRING -> {
                // the name of the key provided by the user is the right most name of the key.
                // so we should check whether the rightmost part of the key name is "." + the name of the key
                if (key.equals(TARGET_KEY) || key.endsWith("." + TARGET_KEY)) {
                    String textualValue = jsonValue.toString();
                    textualValue = textualValue.replaceAll("\\n", ". ");
                    textualValue = textualValue.replaceAll("\\R", ". ");
                    if (textualValue.startsWith("\"")) {
                        textualValue = textualValue.substring(1);
                    }
                    if (textualValue.endsWith("\"")) {
                        textualValue = textualValue.substring(0, textualValue.length() - 1);
                    }
                    foundValues.append(textualValue).append("\n");
                }
            }
            case NUMBER, TRUE, FALSE, NULL -> {
            }
        }
        // Handle other types if necessary
    }
}
