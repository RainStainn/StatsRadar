import java.lang.reflect.*;
import java.util.*;
import local.bedwarstab.bridge.Bridge;

/**
 * Draws one line with stats above players' names (your own only in third person, F5), on the finished picture and in screen coordinates.
 * It only reads from the game. Drawing inside or replacing the player renderer broke names, skins and hitboxes in
 * Badlion, so nothing here may touch how the world or its players are drawn.
 * Names used here: biu RenderManager, avl Timer (c: partial ticks), pk Entity (P,Q,R last and s,t,u current position,
 * K height), avr ScaledResolution, auo.a(2) objective shown below names, avh.aB third person, adm.a(from, to, ...) ray
 * through the blocks, adm.p(cj).c() block at a position (t() material, b() render type), arm.s glass.
 */
final class BedwarsTabNametags {
    /** Blocks per font pixel of a Minecraft nametag, and the height of one of its lines. */
    static final double SCALE = 0.016666668d * 1.6d, LINE = 9 * 1.15d * SCALE;
    private static final double RANGE = 64d * 64d;
    /** How long a line-of-sight check stays valid, near and beyond 16 blocks. */
    private static final long SIGHT_NEAR = 50_000_000L, SIGHT_FAR = 150_000_000L;
    private record Label(String text, double x, double y, double scale, double depth, boolean[] seen) { }
    private record Sight(long time, String text, boolean[] seen) { }
    private final ave minecraft;
    private final BedwarsTabCamera camera;
    private final Field timer;
    private final Method canRenderName;
    private final Map<pk, Sight> sights = new WeakHashMap<>();
    BedwarsTabNametags(ave minecraft) throws ReflectiveOperationException {
        this.minecraft = minecraft;
        camera = new BedwarsTabCamera(minecraft);
        Field found = null;
        for (Field field : ave.class.getDeclaredFields()) if (field.getType() == avl.class) found = field;
        if (found == null) throw new NoSuchFieldException("timer");
        timer = found; timer.setAccessible(true);
        canRenderName = bjl.class.getDeclaredMethod("a", pr.class); canRenderName.setAccessible(true);
    }
    void draw() throws ReflectiveOperationException {
        biu manager = minecraft.af(); pk viewer = minecraft.ac();
        if (minecraft.f == null || minecraft.h == null || manager == null || viewer == null) { Bridge.nametagState = "no_world"; return; }
        float partial = ((avl) timer.get(minecraft)).c;
        if (!camera.update(partial)) { Bridge.nametagState = "no_camera"; return; }
        avr screen = new avr(minecraft);
        List<Label> labels = new ArrayList<>();
        int near = 0, allowed = 0, visible = 0;
        for (Object entry : new ArrayList<>(minecraft.f.j)) {
            if (!(entry instanceof bet player) || player.av()) continue;
            boolean own = player == viewer;
            if (own && minecraft.t.aB == 0) continue; // in first person you do not see yourself
            double distance = player.h(viewer);
            if (distance > RANGE) continue;
            near++; Bridge.nametagCalls.incrementAndGet();
            // Minecraft's own rule: no line for invisible players and hidden team names.
            Object renderer = own ? null : manager.a(player);
            if (!own && (!(renderer instanceof bjl) || !(Boolean) canRenderName.invoke(renderer, player))) continue;
            allowed++;
            // Up close, Minecraft moves the name up one line to show a score (such as health) below it.
            boolean score = distance < 100d && player.cp() != null && player.cp().a(2) != null;
            double x = player.P + (player.s - player.P) * partial, z = player.R + (player.u - player.R) * partial,
                y = player.Q + (player.t - player.Q) * partial + player.K + 0.5d + (score ? 2 : 1) * LINE;
            double[] place = camera.project(x, y, z);
            double depth = place[2];
            if (depth < 0.1d || Math.abs(place[0]) > 1.2d || Math.abs(place[1]) > 1.2d) continue;
            visible++;
            String line = Bridge.nametag(player);
            if (line == null || line.isEmpty()) continue;
            labels.add(new Label(line, (place[0] + 1d) / 2d * screen.c(), (1d - place[1]) / 2d * screen.d(),
                camera.zoom() * screen.d() / 2d / depth * SCALE, depth, seen(player, line, x, y, z, depth)));
        }
        Bridge.nametagState = "ready near=" + near + " allowed=" + allowed + " on_screen=" + visible + " drawn=" + labels.size();
        if (labels.isEmpty()) return;
        labels.sort(Comparator.comparingDouble(Label::depth).reversed()); // near lines over far ones
        for (Label label : labels) draw(label);
        bfl.c(1f, 1f, 1f, 1f);
    }
    /**
     * Which characters are in view. A line can be half behind a pillar, and the finished picture no longer knows what is
     * in front, so every character gets its own ray through the blocks. The answers are kept for a moment.
     */
    private boolean[] seen(pk player, String text, double x, double y, double z, double depth) {
        long now = System.nanoTime(); Sight known = sights.get(player);
        if (known != null && known.text().equals(text) && now - known.time() <= (depth < 16 ? SIGHT_NEAR : SIGHT_FAR)) return known.seen();
        avn font = minecraft.k; boolean[] seen = new boolean[text.length()];
        double[] eye = camera.position(), right = camera.axis(0), up = camera.axis(1);
        double start = -(font.a(text) / 2), down = -4 * SCALE; // through the middle of the letters
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '§') { i++; continue; }
            double across = (start + (font.a(text.substring(0, i)) + font.a(text.substring(0, i + 1))) / 2d) * SCALE;
            seen[i] = clear(new aui(eye[0], eye[1], eye[2]), new aui(x + right[0] * across + up[0] * down,
                y + right[1] * across + up[1] * down, z + right[2] * across + up[2] * down));
        }
        sights.put(player, new Sight(now, text, seen)); return seen;
    }
    /** True when no block hides the end of the ray. Glass and invisible barriers do not hide anything. */
    private boolean clear(aui from, aui to) {
        double dx = to.a - from.a, dy = to.b - from.b, dz = to.c - from.c, length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 0.01) return true;
        for (int step = 0; step < 12; step++) {
            auh hit = minecraft.f.a(from, to, false, true, false);
            if (hit == null || hit.a() == null) return true;
            afh block = minecraft.f.p(hit.a()).c();
            if (block.t() != arm.s && block.b() != -1) return false;
            // Go on just behind this side of the glass.
            from = new aui(hit.c.a + dx / length * 0.01, hit.c.b + dy / length * 0.01, hit.c.c + dz / length * 0.01);
            if ((to.a - from.a) * dx + (to.b - from.b) * dy + (to.c - from.c) * dz <= 0) return true;
        }
        return true;
    }
    /** Same look as a Minecraft nametag: dark box, bright text in view and faint text behind walls. */
    private void draw(Label label) {
        avn font = minecraft.k; String text = label.text(); int half = font.a(text) / 2;
        bfl.E();
        try {
            bfl.b((float) label.x(), (float) label.y(), 0f);
            bfl.a((float) label.scale(), (float) label.scale(), 1f);
            avp.a(-half - 1, -1, half + 1, 8, 0x40000000);
            bfl.l(); bfl.a(770, 771, 1, 0); // the box switches blending off
            // Neighboring characters that are both in view or both hidden are drawn together; each part starts with the colour codes before it.
            StringBuilder codes = new StringBuilder(); String before = ""; int start = 0; Boolean bright = null;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '§' && i + 1 < text.length()) { codes.append(text, i, i + 2); i++; continue; }
                if (bright != null && bright != label.seen()[i]) { part(font, text, before, start, i, half, bright); start = i; before = codes.toString(); }
                bright = label.seen()[i];
            }
            if (bright != null) part(font, text, before, start, text.length(), half, bright);
            Bridge.nametagRows.incrementAndGet();
        } finally { bfl.F(); }
    }
    private static void part(avn font, String text, String codes, int start, int end, int half, boolean bright) {
        font.a(codes + text.substring(start, end), (float) (font.a(text.substring(0, start)) - half), 0f, bright ? -1 : 0x50FFFFFF, false);
    }
}
