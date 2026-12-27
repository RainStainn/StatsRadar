import java.lang.reflect.*;
import java.util.*;
import local.bedwarstab.bridge.Bridge;

/**
 * Draws one line with stats above other players' names, on the finished picture and in screen coordinates.
 * It only reads from the game. Drawing inside or replacing the player renderer broke names, skins and hitboxes in
 * Badlion, so nothing here may touch how the world or its players are drawn.
 * Names used here: biu RenderManager, avl Timer (c: partial ticks), pk Entity (P,Q,R last and s,t,u current position,
 * K height), avr ScaledResolution, auo.a(2) objective shown below names.
 */
final class BedwarsTabNametags {
    /** Blocks per font pixel of a Minecraft nametag, and the height of one of its lines. */
    static final double SCALE = 0.016666668d * 1.6d, LINE = 9 * 1.15d * SCALE;
    private static final double RANGE = 64d * 64d;
    private static final long SIGHT_NANOS = 100_000_000L;
    private record Label(String text, double x, double y, double scale, double depth, boolean seen) { }
    private record Sight(long time, boolean seen) { }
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
            if (!(entry instanceof bet player) || player == viewer || player.av()) continue;
            double distance = player.h(viewer);
            if (distance > RANGE) continue;
            near++; Bridge.nametagCalls.incrementAndGet();
            // Minecraft's own rule: no line for yourself, invisible players and hidden team names.
            Object renderer = manager.a(player);
            if (!(renderer instanceof bjl) || !(Boolean) canRenderName.invoke(renderer, player)) continue;
            allowed++;
            // Up close, Minecraft moves the name up one line to show a score (such as health) below it.
            boolean score = distance < 100d && player.cp() != null && player.cp().a(2) != null;
            double[] place = camera.project(player.P + (player.s - player.P) * partial,
                player.Q + (player.t - player.Q) * partial + player.K + 0.5d + (score ? 2 : 1) * LINE,
                player.R + (player.u - player.R) * partial);
            double depth = place[2];
            if (depth < 0.1d || Math.abs(place[0]) > 1.2d || Math.abs(place[1]) > 1.2d) continue;
            visible++;
            String line = Bridge.nametag(player);
            if (line == null || line.isEmpty()) continue;
            labels.add(new Label(line, (place[0] + 1d) / 2d * screen.c(), (1d - place[1]) / 2d * screen.d(),
                camera.zoom() * screen.d() / 2d / depth * SCALE, depth, seen(player)));
        }
        Bridge.nametagState = "ready near=" + near + " allowed=" + allowed + " on_screen=" + visible + " drawn=" + labels.size();
        if (labels.isEmpty()) return;
        labels.sort(Comparator.comparingDouble(Label::depth).reversed()); // near lines over far ones
        for (Label label : labels) draw(label);
        bfl.c(1f, 1f, 1f, 1f);
    }
    /** Line of sight; checked ten times per second because it walks through the blocks in between. */
    private boolean seen(pk player) {
        long now = System.nanoTime(); Sight known = sights.get(player);
        if (known == null || now - known.time() > SIGHT_NANOS) sights.put(player, known = new Sight(now, minecraft.h.t(player)));
        return known.seen();
    }
    /** Same look as a Minecraft nametag: dark box, bright text in view and faint text behind walls. */
    private void draw(Label label) {
        avn font = minecraft.k; int half = font.a(label.text()) / 2;
        bfl.E();
        try {
            bfl.b((float) label.x(), (float) label.y(), 0f);
            bfl.a((float) label.scale(), (float) label.scale(), 1f);
            avp.a(-half - 1, -1, half + 1, 8, 0x40000000);
            bfl.l(); bfl.a(770, 771, 1, 0); // the box switches blending off
            font.a(label.text(), (float) -half, 0f, label.seen() ? -1 : 0x50FFFFFF, false);
            Bridge.nametagRows.incrementAndGet();
        } finally { bfl.F(); }
    }
}
