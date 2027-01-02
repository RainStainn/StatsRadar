package local.bedwarstab.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import local.bedwarstab.config.DisplaySettings;

/**
 * Reminds once per Hypixel key: two hours before a development key ends, and when Hypixel rejects it. The key's age is
 * counted from when it was entered, or else from when the game first saw it. Also answers /apikeycheck. Only a short fingerprint is stored, from which the key cannot be worked
 * out. Java 8 compatible: shared with the Forge mod.
 */
final class KeyReminder {
    static final long REMIND_AFTER = 22 * 3600000L, ENDS_AFTER = 24 * 3600000L;
    private static final String RENEW = " Get a new one at §fdeveloper.hypixel.net§7 and paste it in §f/config§7 → API keys.";
    /** Setting with the time the Hypixel key was entered (milliseconds); written wherever the key can be changed, also by the desktop app. */
    static final String ENTERED = "hypixelKeySince";
    private final Path root, file;
    private String key = "", rejected = "";
    private long since;
    private boolean reminded;
    KeyReminder(Path root) { this.root = root; file = root.resolve("key-age.properties"); }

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
        return StatsService.CHAT_PREFIX + "§eYour Hypixel key ends in about " + duration(ENDS_AFTER - age) + "§7, if it is a normal 24-hour key." + RENEW;
    }
    /** The answer to /apikeycheck. The end is only worked out: Hypixel does not tell it. */
    synchronized List<String> check(String current, boolean invalid, long now) {
        String title = StatsService.CHAT_PREFIX + "§7Hypixel key: ";
        if (current == null || current.isEmpty()) return Collections.singletonList(title + "§cnone entered.§7" + RENEW);
        if (!current.equals(key)) load(current, now);
        long age = Math.max(0, now - since), rest = ENDS_AFTER - age; String entered = " §8(entered " + duration(age) + " ago)";
        if (invalid) return Collections.singletonList(title + "§crejected by Hypixel, it has probably expired" + entered + "§7." + RENEW);
        if (rest <= 0) return Arrays.asList(title + "§eshould have ended " + duration(-rest) + " ago" + entered,
            StatsService.CHAT_PREFIX + "§7Hypixel has not rejected it so far. If it stops working:" + RENEW);
        return Arrays.asList(title + (age < REMIND_AFTER ? "§a" : "§e") + "about " + duration(rest) + " left" + entered,
            StatsService.CHAT_PREFIX + "§7Counted from when you entered it, for a normal 24-hour key.");
    }
    private static String duration(long millis) {
        long minutes = millis / 60000;
        return (minutes >= 60 ? minutes / 60 + " h " : "") + minutes % 60 + " min";
    }
    /** Changes the Hypixel key in the settings and remembers when; entering the same key again does not start a new day. */
    static void enter(Properties settings, String value, long now) {
        if (value.equals(settings.getProperty("hypixelKey", "").trim())) return;
        if (value.isEmpty()) { settings.remove("hypixelKey"); settings.remove(ENTERED); return; }
        settings.setProperty("hypixelKey", value); settings.setProperty(ENTERED, Long.toString(now));
    }
    private long entered(String current, long now) {
        try {
            Properties settings = DisplaySettings.read(root);
            long time = Long.parseLong(settings.getProperty(ENTERED, ""));
            if (time > 0 && time <= now && current.equals(settings.getProperty("hypixelKey", "").trim())) return time;
        } catch (IOException | IllegalArgumentException e) { /* not known */ }
        return now;
    }
    private void load(String current, long now) {
        key = current; since = entered(current, now); reminded = false;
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
