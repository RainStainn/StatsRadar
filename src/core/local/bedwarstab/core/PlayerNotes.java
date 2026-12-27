package local.bedwarstab.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Your own notes about players (/srnote), kept only on this PC in notes.properties and tied to the account, so they
 * survive a name change. Java 8 compatible: shared with the Forge mod.
 */
final class PlayerNotes {
    static final int MAX_LENGTH = 100;
    private final Path file;
    private Map<UUID, String> notes = new HashMap<UUID, String>();
    PlayerNotes(Path root) {
        file = root.resolve("notes.properties");
        try { notes = read(); } catch (IOException | IllegalArgumentException e) { /* the file stays as it is; see put */ }
    }
    private Map<UUID, String> read() throws IOException {
        Map<UUID, String> found = new HashMap<UUID, String>();
        if (!Files.isRegularFile(file)) return found;
        Properties saved = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) { saved.load(reader); }
        for (String key : saved.stringPropertyNames()) try { found.put(UUID.fromString(key), clean(saved.getProperty(key))); }
        catch (IllegalArgumentException ignored) { /* not a player */ }
        return found;
    }
    /** One line without colour codes. */
    static String clean(String text) {
        String line = text.replaceAll("§.?|\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
        return line.length() > MAX_LENGTH ? line.substring(0, MAX_LENGTH).trim() : line;
    }
    synchronized boolean isEmpty() { return notes.isEmpty(); }
    synchronized String get(UUID uuid) { return notes.get(uuid); }
    /** Saves a note, or removes it when the text is empty. An unreadable file is never overwritten. */
    synchronized void put(UUID uuid, String text) throws IOException {
        Map<UUID, String> next;
        try { next = read(); } catch (IllegalArgumentException e) { throw new IOException("Unreadable notes", e); }
        String line = clean(text);
        if (line.isEmpty()) next.remove(uuid); else next.put(uuid, line);
        Properties saved = new Properties();
        for (Map.Entry<UUID, String> note : next.entrySet()) saved.setProperty(note.getKey().toString(), note.getValue());
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "notes-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temp)) { saved.store(writer, "StatsRadar - notes about players"); }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
        notes = next;
    }
}
