package local.bedwarstab.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/**
 * Reminds once per Hypixel key: two hours before a development key ends, and when Hypixel rejects it. The key's age is
 * counted from when StatsRadar first saw it. Only a short fingerprint is stored, from which the key cannot be worked
 * out. Java 8 compatible: shared with the Forge mod.
 */
final class KeyReminder {
    static final long REMIND_AFTER = 22 * 3600000L, ENDS_AFTER = 24 * 3600000L;
    private static final String RENEW = " Get a new one at §fdeveloper.hypixel.net§7 and paste it in §f/config§7 → API keys.";
    private final Path file;
    private String key = "", rejected = "";
    private long since;
    private boolean reminded;
    KeyReminder(Path root) { file = root.resolve("key-age.properties"); }

    /** The line to show now, or null. */
    synchronized String poll(String current, boolean invalid, long now) {
        if (current == null || current.isEmpty()) return null;
        if (!current.equals(key)) load(current, now);
        if (invalid) {
            if (rejected.equals(current)) return null;
            rejected = current; reminded = true; save();
            return StatsService.CHAT_PREFIX + "§cHypixel rejects your API key – it has probably expired.§7" + RENEW;
        }
        long age = now - since;
        if (reminded || age < REMIND_AFTER || age >= ENDS_AFTER) return null;
        reminded = true; save();
        long minutes = (ENDS_AFTER - age) / 60000;
        return StatsService.CHAT_PREFIX + "§eYour Hypixel key ends in about " + (minutes >= 60 ? minutes / 60 + " h " : "") + minutes % 60
            + " min§7, if it is a normal 24-hour key." + RENEW;
    }
    private void load(String current, long now) {
        key = current; since = now; reminded = false;
        Properties saved = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            saved.load(reader);
            if (fingerprint(current).equals(saved.getProperty("key"))) {
                since = Math.min(now, Long.parseLong(saved.getProperty("since", "")));
                reminded = Boolean.parseBoolean(saved.getProperty("reminded")); return;
            }
        } catch (IOException | IllegalArgumentException e) { /* first key, or start counting again */ }
        save();
    }
    private void save() {
        Properties saved = new Properties();
        saved.setProperty("key", fingerprint(key)); saved.setProperty("since", Long.toString(since)); saved.setProperty("reminded", Boolean.toString(reminded));
        try (Writer writer = Files.newBufferedWriter(file)) { saved.store(writer, "StatsRadar - when the Hypixel key was entered"); }
        catch (IOException e) { /* only the reminder after a restart is lost */ }
    }
    static String fingerprint(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 8; i++) text.append(String.format("%02x", hash[i]));
            return text.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
