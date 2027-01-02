package local.bedwarstab.core;

import java.nio.file.*;
import java.util.*;
import local.bedwarstab.config.*;

/** Rules behind neighbor teams, chat stats, notes, the winstreak column and the key reminder. */
public class ExtrasTest {
    public static void main(String[] args) throws Exception {
        TreeSet<Integer> eight = new TreeSet<>(List.of(0, 1, 2, 3, 4, 5, 6, 7)), four = new TreeSet<>(List.of(0, 1, 2, 3));
        check(Neighbors.next(0, eight).equals(List.of(7, 1)), "red: gray and blue");
        check(Neighbors.next(2, eight).equals(List.of(1, 3)), "green: blue and yellow");
        check(Neighbors.next(7, eight).equals(List.of(6, 0)), "gray: pink and red");
        check(Neighbors.next(0, four).equals(List.of(3, 1)), "four teams, red: yellow and blue");
        check(Neighbors.next(0, new TreeSet<>(List.of(0, 1))).equals(List.of(1)) && Neighbors.next(0, new TreeSet<>(List.of(0))).isEmpty() && Neighbors.next(-1, four).isEmpty(), "small maps and an unknown own team");
        check(Neighbors.team("§8") == 7 && Neighbors.team("§7") == 7 && Neighbors.team("§9") == 1 && Neighbors.team("§6") == -1, "team colours");

        String[][] lines = {{"§7[§a100✫§7] §c[RED] §b[MVP§c+§b] Some_Name§f: hi", "Some_Name"}, {"Name1: hi there: x", "Name1"}, {"[SHOUT] [BLUE] Name1: rush", "Name1"},
            {"Party > [VIP] Name1: yo", "Name1"}, {"Guild > [MVP+] Name1 [GM]: yo", "Name1"}, {"From [MVP++] Name1: psst", "Name1"}, {"[120✫] [✪] Name1: x", "Name1"}};
        for (String[] line : lines) check(line[1].equals(ChatStats.speaker(line[0])), "speaker of " + line[0] + ": " + ChatStats.speaker(line[0]));
        for (String line : new String[]{"To [MVP+] Name1: hi", "Name1 was killed by Name2.", "BED DESTRUCTION > Red Bed was broken by Name1!", "[StatsRadar] Name1: x", "", "Name1:", "§ayou purchased: x y"})
            check(ChatStats.speaker(line) == null, "not a chat message: " + line + " -> " + ChatStats.speaker(line));
        check(ChatStats.speaker(null) == null, "null text");

        Path root = Files.createTempDirectory(Path.of(args[0]), "extras-");
        UUID player = UUID.fromString("10000000-0000-4000-8000-000000000001");
        new PlayerNotes(root).put(player, "  §cfast \n rusher ä " + "x".repeat(200));
        String note = new PlayerNotes(root).get(player);
        check(note.startsWith("fast rusher ä x") && note.length() == PlayerNotes.MAX_LENGTH, "one plain line, limited, survives a restart: " + note);
        PlayerNotes first = new PlayerNotes(root), second = new PlayerNotes(root); UUID other = UUID.randomUUID();
        first.put(other, "a"); second.put(player, "");
        check(new PlayerNotes(root).get(other).equals("a") && new PlayerNotes(root).get(player) == null, "two games do not overwrite each other's notes");
        check(StatsLookup.noteIn("/srnote Name two words").equals("two words") && StatsLookup.noteIn("/srnote Name") == null && StatsLookup.noteIn("/check Name x") == null, "note text");
        check("Name".equals(StatsLookup.nameIn("/SRNOTE Name two words")) && "".equals(StatsLookup.nameIn("/check two words")) && StatsLookup.nameIn("/srnotes Name") == null, "command names");

        StatsService.Gate gate = new StatsService.Gate();
        StatsService.updateGate(gate, new StatsService.Reply(200, "", "119", "", ""), 1000);
        check(StatsService.spacing(gate, 1000, 550) == 550, "no burst when a list does not say when its quota starts again");
        StatsService.updateGate(gate, new StatsService.Reply(200, "", "119", "60", ""), 1000);
        check(StatsService.spacing(gate, 1000, 550) == 0, "plenty of quota with a known reset: no waiting");
        int lists = Blacklists.Provider.values().length, last = lists - 1; boolean[] active = new boolean[lists]; Arrays.fill(active, true);
        Blacklists.Result[] answers = new Blacklists.Result[lists];
        Arrays.fill(answers, Blacklists.Result.of(new EnumMap<>(Blacklists.Kind.class)));
        check(plain(Blacklists.cell(answers, active)).equals("–"), "clean");
        answers[last] = Blacklists.Result.error("LIMIT"); check(plain(Blacklists.cell(answers, active)).equals("…"), "a request limit is neither an error text nor clean: " + Blacklists.cell(answers, active));
        answers[last] = Blacklists.Result.error("NET"); check(plain(Blacklists.cell(answers, active)).equals("C:NET"), "real errors stay visible");
        try (StatsService service = new StatsService(Files.createTempDirectory(root, "help-"), (url, header, value) -> new StatsService.Reply(0, "", "", "", ""), System::currentTimeMillis, false)) {
            StatsLookup lookup = new StatsLookup(service); String typed = "/SrHelp";
            check("".equals(StatsLookup.nameIn(typed)) && StatsLookup.nameIn("/srhelper") == null, "/srhelp is recognized");
            lookup.start(StatsLookup.commandIn(typed), "", null, "§f"); String help = String.join("\n", lookup.poll());
            for (String command : new String[]{"/config", StatsLookup.STATS, StatsLookup.CHECK, StatsLookup.NOTE, StatsLookup.ADD, StatsLookup.KEY, StatsLookup.HELP}) check(help.contains("§f" + command), "help names " + command);
            check(!help.contains("Usage"), "no usage error");
        }

        stain(root); add(root);

        long hour = 3600000L, start = 1000000000000L; String key = "11111111-2222-3333-4444-555555555555";
        KeyReminder reminder = new KeyReminder(root);
        check(reminder.poll("", false, start) == null && reminder.poll(key, false, start) == null && reminder.poll(key, false, start + 21 * hour) == null, "no early reminder");
        String saved = Files.readString(root.resolve("key-age.properties"));
        check(!saved.contains("1111") && !saved.contains("5555"), "the key itself is not stored");
        reminder = new KeyReminder(root); // game restarted
        String line = reminder.poll(key, false, start + 22 * hour + 30 * 60000);
        check(line != null && line.contains("1 h 30 min"), "reminder before the end, also after a restart: " + line);
        check(reminder.poll(key, false, start + 23 * hour) == null && new KeyReminder(root).poll(key, false, start + 23 * hour) == null, "only once");
        check(reminder.poll(key, true, start + 24 * hour).contains("rejects") && reminder.poll(key, true, start + 24 * hour) == null, "rejected key is reported once");
        check(reminder.poll("new" + key, false, start + 25 * hour) == null && reminder.poll("new" + key, false, start + 47 * hour) != null, "a new key counts from the start");
        check(new KeyReminder(root).poll("lasting", false, start) == null && new KeyReminder(root).poll("lasting", false, start + 900 * hour) == null, "a permanent key is not announced as ending");

        keyCheck(root);
        DisplaySettings only = new DisplaySettings(EnumSet.of(DisplaySettings.Category.WINSTREAK));
        String json = "{\"success\":true,\"player\":{\"stats\":{\"Bedwars\":{\"winstreak\":12,\"eight_two_winstreak\":0}}}}";
        check(plain(StatsService.parseBedwars(json, "overall", only)).equals("12 WS") && plain(StatsService.parseBedwars(json, "eight_two", only)).equals("0 WS"), "winstreak per mode");
        check(plain(StatsService.parseBedwars(json, "four_four", only)).equals("? WS"), "a hidden winstreak is not 0");
        check(ColumnOrder.parse("Name,Wins,HP").indexOf("WS") == ColumnOrder.parse("Name,Wins,HP").indexOf("Wins") + 1, "saved orders get the new column behind Wins");
        System.out.println("PASS: neighbor teams, chat speakers, notes, key reminder and winstreak");
    }
    /** A lobby of 40 costs Stain two requests; every answer reaches its own player. */
    private static void stain(Path base) throws Exception {
        Path root = Files.createTempDirectory(base, "stain-"); Properties p = new Properties();
        p.setProperty("stainKey", "s-test"); p.setProperty("useVega", "false"); p.setProperty("useCaramel", "false"); DisplaySettings.write(root, p);
        List<String> bodies = new ArrayList<>(); String[] mode = {"ok"}; long[] clock = {1000000};
        StatsService.Transport transport = new StatsService.Transport() {
            @Override public StatsService.Reply fetch(String url, String header, String key) { throw new AssertionError("unexpected GET " + url); }
            @Override public StatsService.Reply post(String url, String header, String key, String json) {
                check(url.equals("https://api.stainbot.workers.dev/v1/check") && header.equals("Authorization") && key.equals("Bearer s-test"), "address and key header");
                bodies.add(json);
                if (mode[0].equals("limit")) return new StatsService.Reply(429, "", "", "", "30");
                StringBuilder results = new StringBuilder(); java.util.regex.Matcher id = java.util.regex.Pattern.compile("[0-9a-f-]{36}").matcher(json);
                while (id.find()) results.append(results.length() == 0 ? "" : ",").append("{\"input\":\"").append(mode[0].equals("mixed") ? UUID.randomUUID() : id.group()).append("\",\"status\":\"")
                    .append(id.group().endsWith("07") ? "listed\",\"entry\":{\"reason\":\"KillAura\",\"confidence\":\"confirmed\"}}" : "not_listed\",\"entry\":null}");
                return new StatsService.Reply(200, "{\"results\":[" + results + "]}", "", "", "");
            }
        };
        List<DisplaySettings.Category> column = List.of(DisplaySettings.Category.BLACKLIST); List<UUID> lobby = new ArrayList<>();
        for (int i = 0; i < 40; i++) lobby.add(UUID.fromString(String.format("10000000-0000-4000-8000-0000000000%02d", i)));
        try (StatsService service = new StatsService(root, transport, () -> clock[0], false)) {
            service.applyDisplaySettings(new DisplaySettings(EnumSet.of(DisplaySettings.Category.BLACKLIST)));
            for (int round = 0; round < 3; round++) {
                for (UUID player : lobby) service.tableCells(player, column);
                for (int i = 0; i < 40; i++) service.pump();
                if (round == 0) {
                    check(bodies.size() == 2, "40 players, 32 per request: " + bodies.size());
                    mode[0] = "limit"; clock[0] += 301000;
                } else if (round == 1) { mode[0] = "mixed"; clock[0] += 61000; check(plain(service.tableCells(lobby.get(7), column)[0]).equals("CHEAT S"), "a limit keeps the earlier tag"); }
                for (int i = 0; round == 0 && i < 40; i++) check(plain(service.tableCells(lobby.get(i), column)[0]).equals(i == 7 ? "CHEAT S" : "–"), "answer of player " + i);
            }
            check(plain(service.tableCells(lobby.get(7), column)[0]).equals("S:?"), "answers for other players are refused");
        }
    }
    /** /apikeycheck counts from when the key was entered, even when the game starts hours later. */
    private static void keyCheck(Path base) throws Exception {
        Path root = Files.createTempDirectory(base, "keycheck-"); long minute = 60000, hour = 60 * minute; long[] now = {1000000000000L}; int[] code = {200};
        StatsService.Transport transport = (url, header, key) -> new StatsService.Reply(code[0], "{\"success\":true,\"player\":null}", "", "", "");
        try (StatsService service = new StatsService(root, transport, () -> now[0], false)) {
            StatsLookup lookup = new StatsLookup(service);
            check("".equals(StatsLookup.nameIn("/ApiKeyCheck")) && StatsLookup.nameIn("/apikeychecks") == null, "/apikeycheck is recognized");
            check(keyText(lookup).contains("none entered"), "no key");
            service.saveCredential(0, "first-key");
            check(Long.toString(now[0]).equals(DisplaySettings.read(root).getProperty(KeyReminder.ENTERED)), "time saved with the key");
        }
        now[0] += 10 * hour + 40 * minute; // the game starts later
        try (StatsService service = new StatsService(root, transport, () -> now[0], false)) {
            StatsLookup lookup = new StatsLookup(service); String text = keyText(lookup);
            check(text.contains("about 13 h 20 min left (entered 10 h 40 min ago)") && !text.contains("first-key"), text);
            service.saveCredential(0, "first-key"); check(keyText(lookup).contains("13 h 20 min left"), "the same key again does not start a new day");
            now[0] += 14 * hour; text = keyText(lookup); check(text.contains("should have ended 40 min ago") && text.contains("not rejected"), text);
            code[0] = 403; UUID player = UUID.fromString("10000000-0000-4000-8000-000000000009");
            service.tableCells(player, List.of(DisplaySettings.Category.FKDR)); service.pump();
            check(keyText(lookup).contains("rejected by Hypixel"), "rejected key: " + keyText(lookup));
        }
        Properties settings = DisplaySettings.read(root); KeyReminder.enter(settings, "second-key", now[0]); DisplaySettings.write(root, settings);
        try (StatsService service = new StatsService(root, transport, () -> now[0], false)) {
            check(keyText(new StatsLookup(service)).contains("about 24 h 0 min left"), "a new key starts again");
            service.saveCredential(0, "-"); check(!DisplaySettings.read(root).containsKey("hypixelKey") && !DisplaySettings.read(root).containsKey(KeyReminder.ENTERED), "removed together");
        }
    }
    private static String keyText(StatsLookup lookup) { lookup.start(StatsLookup.KEY, "", null, "§f"); return plain(String.join(" | ", lookup.poll())); }
    /** /sradd sends one player once; only a moderator key works, and a refusal does not stop the normal lookups. */
    private static void add(Path base) throws Exception {
        UUID player = UUID.fromString("10000000-0000-4000-8000-000000000007");
        check("Name".equals(StatsLookup.nameIn("/SRADD Name kill aura")) && StatsLookup.noteIn("/sradd Name kill aura").equals("kill aura") && StatsLookup.nameIn("/sradds Name x") == null, "/sradd is recognized");
        Path root = Files.createTempDirectory(base, "add-"); Properties p = new Properties();
        p.setProperty("stainKey", "s-test"); p.setProperty("useVega", "false"); p.setProperty("useCaramel", "false"); DisplaySettings.write(root, p);
        int[] code = {201}, checks = {0}; List<String> sent = Collections.synchronizedList(new ArrayList<>());
        StatsService.Transport transport = new StatsService.Transport() {
            @Override public StatsService.Reply fetch(String url, String header, String key) {
                check(url.equals("https://api.mojang.com/users/profiles/minecraft/Offline") && key.isEmpty(), "only the name lookup: " + url);
                return new StatsService.Reply(200, "{\"id\":\"" + player.toString().replace("-", "") + "\",\"name\":\"Offline\"}", "", "", "");
            }
            @Override public StatsService.Reply post(String url, String header, String key, String json) {
                check(header.equals("Authorization") && key.equals("Bearer s-test"), "key header");
                if (url.endsWith("/v1/check")) { checks[0]++; return new StatsService.Reply(200, "{\"results\":[{\"input\":\"" + player + "\",\"status\":\"not_listed\"}]}", "", "", ""); }
                check(url.equals("https://api.stainbot.workers.dev/v1/blacklist"), "address: " + url);
                sent.add(json); return new StatsService.Reply(code[0], "", "", "", "");
            }
        };
        List<DisplaySettings.Category> column = List.of(DisplaySettings.Category.BLACKLIST);
        try (StatsService service = new StatsService(root, transport, () -> 1000000, false)) {
            service.applyDisplaySettings(new DisplaySettings(EnumSet.of(DisplaySettings.Category.BLACKLIST)));
            StatsLookup lookup = new StatsLookup(service);
            for (String reason : new String[]{null, "  ", "§c", "ab", "x".repeat(201)}) {
                lookup.start(StatsLookup.ADD, "Name", player, "§f", reason); String line = String.join("", lookup.poll());
                check(line.contains("Usage") || line.contains("characters"), "a reason is needed: " + line);
            }
            lookup.start(StatsLookup.ADD, "Nick", UUID.fromString("10000000-0000-1000-8000-000000000007"), "§f", "cheating");
            check(plain(String.join("", lookup.poll())).contains("Nothing was added") && sent.isEmpty(), "a nick is never added");
            service.tableCells(player, column); service.pump(); check(checks[0] == 1, "loaded once");
            Object[][] cases = {{201, "Added to the Stain blacklist: Name – kill \"aura\""}, {403, "Only Stain moderators"}, {409, "already on"}, {401, "rejects your key"}, {404, "does not know"}, {400, "did not accept"}, {429, "limit"}, {503, "HTTP503"}, {0, "/check"}};
            for (Object[] c : cases) {
                code[0] = (Integer) c[0]; sent.clear(); lookup.start(StatsLookup.ADD, "Name", player, "§c", " kill  \"aura\" ");
                lookup.start(StatsLookup.ADD, "name", player, "§c", "second time");
                String line = answer(lookup); check(line.contains((String) c[1]), c[0] + ": " + line);
                check(sent.equals(List.of("{\"player\":\"" + player + "\",\"reason\":\"kill \\\"aura\\\"\"}")), "sent exactly once: " + sent);
                service.tableCells(player, column); service.pump(); check(checks[0] == 2, "asked again after adding, not after a refusal: " + checks[0]);
                check(plain(service.tableCells(player, column)[0]).equals("–"), "a refusal does not stop the lookups");
            }
            code[0] = 201; sent.clear(); lookup.start(StatsLookup.ADD, "Offline", null, "§f", "cheating");
            check(answer(lookup).contains("Added") && sent.size() == 1 && sent.get(0).contains(player.toString()), "a player outside the lobby is found by name");
        }
        p.setProperty("stainKey", ""); DisplaySettings.write(root, p); sent.clear();
        try (StatsService service = new StatsService(root, transport, () -> 1000000, false)) {
            StatsLookup lookup = new StatsLookup(service); lookup.start(StatsLookup.ADD, "Name", player, "§f", "cheating");
            check(answer(lookup).contains("moderator key") && sent.isEmpty(), "without a key nothing is sent");
        }
    }
    private static String answer(StatsLookup lookup) throws Exception {
        for (int i = 0; i < 300; i++) { List<String> lines = lookup.poll(); if (!lines.isEmpty()) return plain(String.join("|", lines)); Thread.sleep(10); }
        throw new AssertionError("no answer");
    }
    private static String plain(String text) { return text.replaceAll("§.", ""); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
