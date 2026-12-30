import java.nio.file.*;
import java.lang.instrument.*;
import java.security.ProtectionDomain;
import local.bedwarstab.Boot;
import local.bedwarstab.bridge.Bridge;

/** Simulate a downstream client transformer erasing every method patch. */
public class DirectIntegrationTest {
    public static void main(String[] args) throws Exception {
        System.setProperty("bedwarstab.dataDir", Path.of(args[0], "direct-state").toString());
        ave mc = ave.A(); awh original = mc.q.tab();
        Path state = Path.of(args[0], "direct-state"); Files.createDirectories(state);
        Files.writeString(state.resolve("settings.properties"), "hypixelAliases=free.stopthelag.lol\nuseVega=false\nuseCaramel=false\n");
        mc.serverData.b = "free.stopthelag.lol:25565";
        bln renderer = mc.renderManager.renderer();
        Boot.agentmain("attach|" + args[0], TestAgent.instrumentation);
        ClassFileTransformer erase = new ClassFileTransformer() {
            public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
                if (!java.util.Set.of("awh", "awv", "ave").contains(name)) return null;
                try (var input = DirectIntegrationTest.class.getClassLoader().getResourceAsStream(name + ".class")) { return input.readAllBytes(); }
                catch (Exception e) { throw new AssertionError(e); }
            }
        };
        TestAgent.instrumentation.addTransformer(erase, true);
        TestAgent.instrumentation.retransformClasses(awh.class, awv.class, ave.class);
        if (!original.a(new bdc()).equals("Player")) throw new AssertionError("method patch was not erased");
        pump(mc, 300);
        if (!mc.q.tab().getClass().getName().equals("BedwarsTabPlayerTabOverlay")) throw new AssertionError("direct overlay not installed");
        nametags(mc);
        if (!mc.q.tab().a(new bdc()).contains("BW:") || !mc.q.tab().header.equals("original header")) throw new AssertionError("direct overlay decoration/state failed");
        mc.network.players.add(new bdc());
        avp.reset(854, 480);
        int previousRenders = awh.vanillaRenders;
        mc.q.tab().a(854, new auo(), new auk());
        if (awh.vanillaRenders != previousRenders || avp.texts.stream().noneMatch(t -> t.value().equals("BBLR")) ||
            avp.texts.stream().noneMatch(t -> t.value().equals("Blacklist"))) throw new AssertionError("real agent table data did not reach renderer");
        // Use the real installed OptiFine GuiChatOF class, with lightweight Minecraft fixtures.
        awv chat = (awv) Class.forName("net.optifine.gui.GuiChatOF").getConstructor(awv.class).newInstance(new awv("draft text"));
        mc.a(chat); pump(mc, 200);
        if (!mc.m.getClass().getName().equals("BedwarsTabOptifineChatScreen")) throw new AssertionError("OptiFine chat not wrapped");
        if (!ayb.getGuiChatText((awv) mc.m).equals("draft text")) throw new AssertionError("chat draft lost");
        awv wrapped = (awv) mc.m;
        wrapped.submit("/config", 28);
        if (wrapped.forwarded != 0 || mc.m == null || !mc.m.getClass().getName().equals("BedwarsTabConfigScreen")) throw new AssertionError("local command failed without method patch");
        int nametagToggle = local.bedwarstab.config.DisplaySettings.Category.values().length;
        if (!Bridge.config(-1)[nametagToggle].contains("Nametag stats: §aON")) throw new AssertionError("nametag setting should default on");
        Bridge.config(nametagToggle);
        if (!Bridge.config(-1)[nametagToggle].contains("Nametag stats: §cOFF") ||
            !Files.readString(state.resolve("settings.properties")).contains("showNametagStats=false")) throw new AssertionError("nametag setting did not persist");
        Bridge.config(nametagToggle);
        mc.a(new awv("ordinary draft")); pump(mc, 200);
        wrapped = (awv) mc.m; wrapped.submit("/party list", 28);
        if (wrapped.forwarded != 1 || mc.m != null) throw new AssertionError("ordinary chat behavior changed");
        AutoWhoScenario.run();
        mc.q.tab().header = "updated header";
        Boot.agentmain("detach|" + args[0], TestAgent.instrumentation); pump(mc, 100);
        if (mc.q.tab() != original || !original.header.equals("updated header")) throw new AssertionError("original Tab state not restored");
        if (mc.renderManager.renderer() != renderer || renderer.getClass() != bln.class) throw new AssertionError("player renderer was replaced");
        TestAgent.instrumentation.removeTransformer(erase);
        System.out.println("PASS: direct Tab, real OptiFine chat, /config, automatic /who on configured alias, nametag stats above the name and restoration with all bytecode hooks erased");
    }
    /** Stats are drawn on the HUD above the projected name; the player renderer and the drawing state stay untouched. */
    private static void nametags(ave mc) {
        bln before = mc.renderManager.renderer();
        var handler = Bridge.nametagHandler;
        Bridge.nametagHandler = values -> "stats";
        bet self = new bet(java.util.UUID.randomUUID()), player = new bet(java.util.UUID.randomUUID());
        self.p = self.s = 100; self.q = self.t = 64; self.r = self.u = 100; self.y = self.A = 180; // facing north
        mc.f.j.clear(); mc.f.j.add(self); mc.f.j.add(player);
        // Halfway between two ticks the player stands 2 blocks right of and 10 blocks in front of the camera entity.
        player.P = 101; player.s = 103; player.Q = player.t = 64; player.R = 89; player.u = 91;
        float f = (float) (1 / Math.tan(Math.toRadians(35))), aspect = 854f / 480f;
        double size = 0.016666668 * 1.6, line = 9 * 1.15 * size, above = 1.8 + 0.5 - 1.62;
        label(mc, null, 0, 0, 0, 0);
        if (!Bridge.nametagState.equals("no_world")) throw new AssertionError("missing viewer not reported: " + Bridge.nametagState);
        mc.viewer = self;
        // Minecraft's first-person camera sits 0.1 blocks behind the eyes.
        double x = 427 + 2.0 / 10.1 * f / aspect * 427, pixels = f * 240 / 10.1;
        label(mc, "stats", x, 240 - (above + line) * pixels, size * pixels, -1);
        player.distance = 50; player.board.belowName = new auk(); label(mc, "stats", x, 240 - (above + 2 * line) * pixels, size * pixels, -1);
        player.distance = 5000; label(mc, null, 0, 0, 0, 0); player.distance = 400;
        player.sneaking = true; label(mc, null, 0, 0, 0, 0); player.sneaking = false;
        player.nameHidden = true; label(mc, null, 0, 0, 0, 0); player.nameHidden = false;
        Bridge.nametagHandler = values -> null; label(mc, null, 0, 0, 0, 0); Bridge.nametagHandler = values -> "stats";
        self.y = self.A = 0; label(mc, null, 0, 0, 0, 0); // turned around: the player is behind the camera
        self.sleeping = true; label(mc, null, 0, 0, 0, 0); self.sleeping = false;
        // Looking straight at the spot puts the line in the middle of the screen, whatever the direction.
        double up = Math.toDegrees(Math.atan2(above + line, Math.hypot(2, 10))), side = Math.toDegrees(Math.atan2(2, 10));
        self.y = self.A = (float) (180 + side); self.z = self.B = (float) -up;
        double away = Math.sqrt(4 + 100 + (above + line) * (above + line));
        label(mc, "stats", 427, 240, size * f * 240 / (away + 0.1), -1);
        mc.f.j.remove(self); // your own line is checked below
        mc.t.aB = 1; label(mc, "stats", 427, 240, size * f * 240 / (away + 4), -1); // third person, 4 blocks further back
        mc.t.aB = 2; self.y = self.A = (float) side; self.z = self.B = (float) up; // seen from the front, looking away from the player
        label(mc, "stats", 427, 240, size * f * 240 / (away + 4), -1); mc.t.aB = 0;
        // Bobbing at the highest point of a step moves the picture by the walking strength.
        self.y = self.A = 180; self.z = self.B = 0; mc.t.d = true; self.bn = self.bo = 0.1f; self.L = self.M = 0;
        avn.labels.clear(); mc.q.tab().a(false);
        if (avn.labels.size() != 1 || avn.labels.get(0).y() <= 240 - (above + line) * pixels) throw new AssertionError("view bobbing ignored");
        mc.t.d = false;
        // Behind a wall the line is faint; glass and barriers hide nothing; half behind it, only the hidden letters are faint.
        double y = 240 - (above + line) * pixels;
        mc.f.wallFrom = 0; pause(); label(mc, "stats", x, y, size * pixels, 0x50FFFFFF);
        mc.f.wall.material = arm.s; pause(); label(mc, "stats", x, y, size * pixels, -1);
        mc.f.wall.material = arm.d; mc.f.wall.type = -1; pause(); label(mc, "stats", x, y, size * pixels, -1); mc.f.wall.type = 3;
        // The ray to the middle of the line crosses the wall at x = 101.01.
        Bridge.nametagHandler = values -> "§aab§ccd"; mc.f.wallFrom = 100 + 2 * 5.1 / 10.1; pause();
        avn.labels.clear(); mc.q.tab().a(false);
        if (avn.labels.size() != 2 || !avn.labels.get(0).text().equals("§aab§c") || avn.labels.get(0).color() != -1 || !avn.labels.get(1).text().equals("§a§ccd") || avn.labels.get(1).color() != 0x50FFFFFF)
            throw new AssertionError("half hidden line: " + avn.labels);
        mc.f.wallFrom = Double.MAX_VALUE; Bridge.nametagHandler = values -> "stats";
        // Your own line: only in third person, above your head, from behind and from the front.
        mc.f.j.clear(); mc.f.j.add(self); self.P = 100; self.Q = 64; self.R = 100; self.nameHidden = true;
        label(mc, null, 0, 0, 0, 0);
        for (int person = 1; person <= 2; person++) { mc.t.aB = person; label(mc, "stats", 427, 240 - (above + line) * f * 240 / 4, size * f * 240 / 4, -1); }
        self.sneaking = true; label(mc, null, 0, 0, 0, 0); self.sneaking = false; mc.t.aB = 0;
        if (mc.renderManager.renderer() != before || before.getClass() != bln.class || !bfl.transforms.isEmpty()) throw new AssertionError("nametags changed the game's drawing");
        mc.f.j.clear(); mc.viewer = null; Bridge.nametagHandler = handler;
    }
    /** Longer than a line-of-sight answer is kept. */
    private static void pause() { try { Thread.sleep(170); } catch (InterruptedException e) { throw new AssertionError(e); } }
    private static void label(ave mc, String text, double x, double y, double scale, int color) {
        avn.labels.clear(); int frames = mc.q.tab().frames; var matrix = avp.graphics.getTransform();
        mc.q.tab().a(false);
        if (mc.q.tab().frames != frames + 1 || !avp.graphics.getTransform().equals(matrix)) throw new AssertionError("HUD call or matrix not preserved");
        boolean ok = text == null ? avn.labels.isEmpty() : avn.labels.size() == 1 && avn.labels.get(0).text().equals(text) &&
            Math.abs(avn.labels.get(0).x() - x) < 0.01 && Math.abs(avn.labels.get(0).y() - y) < 0.01 &&
            Math.abs(avn.labels.get(0).scale() - scale) < 0.001 && avn.labels.get(0).color() == color;
        if (!ok) throw new AssertionError("nametag " + avn.labels + ", wanted " + text + " at " + x + "/" + y + " scale " + scale + "; " + Bridge.nametagState + " " + Bridge.lastFailure);
    }
    private static void pump(ave mc, long millis) throws InterruptedException {
        long end = System.nanoTime() + millis * 1_000_000;
        while (System.nanoTime() < end) { mc.s(); Thread.sleep(20); }
    }
}
