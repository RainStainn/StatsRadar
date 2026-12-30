import java.lang.reflect.*;

/**
 * Minecraft's camera of the current frame, worked out from the viewing entity the way EntityRenderer does it.
 * The matrices the game normally keeps for this (ActiveRenderInfo) are not filled in Badlion.
 * Names used here: ave Minecraft (ac() viewing entity, d/e window size, t settings), avh settings (aB third person,
 * d view bobbing), bfk EntityRenderer (a(float, boolean) field of view), pk Entity (p,q,r last and s,t,u current
 * position, A/y yaw, B/z pitch, L/M distance walked, aS() eye height), pr EntityLivingBase (au/av/aw hurt time, its
 * maximum and direction, ax death time, bn() health, bJ() sleeping), wn EntityPlayer (bn/bo and aE/aF bobbing).
 */
final class BedwarsTabCamera {
    private static final double DISTANCE = 4; // third person
    private final ave minecraft;
    private final Field entityRenderer;
    private final Method fieldOfView;
    /** Column-major, as OpenGL stores it. */
    private double[] view;
    private double x, y, z, zoom, aspect;
    BedwarsTabCamera(ave minecraft) throws ReflectiveOperationException {
        this.minecraft = minecraft;
        Field found = null;
        for (Field field : ave.class.getDeclaredFields()) if (field.getType() == bfk.class) found = field;
        if (found == null) throw new NoSuchFieldException("entity renderer");
        entityRenderer = found; entityRenderer.setAccessible(true);
        fieldOfView = bfk.class.getDeclaredMethod("a", float.class, boolean.class); fieldOfView.setAccessible(true);
    }
    /** False when there is no normal view, for example in bed. */
    boolean update(float partial) throws ReflectiveOperationException {
        pk entity = minecraft.ac();
        if (entity == null || minecraft.e <= 0 || entity instanceof pr sleeper && sleeper.bJ()) return false;
        double fov = (Float) fieldOfView.invoke(entityRenderer.get(minecraft), partial, true);
        if (!(fov > 0 && fov < 180)) return false;
        zoom = 1 / Math.tan(Math.toRadians(fov) / 2); aspect = (double) minecraft.d / minecraft.e;
        x = mix(entity.p, entity.s, partial); y = mix(entity.q, entity.t, partial); z = mix(entity.r, entity.u, partial);
        view = new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        if (entity instanceof pr living) hurt(living, partial);
        if (minecraft.t.d && entity instanceof wn walker) bob(walker, partial);
        double eyes = entity.aS();
        int person = minecraft.t.aB;
        if (person > 0) {
            // Behind the player, or in front of them looking back.
            if (person == 2) rotate(180, 0, 1, 0);
            double distance = freeDistance(entity, eyes, person == 2);
            translate(0, 0, person == 2 ? distance : -distance);
        } else translate(0, 0, -0.1);
        rotate(mix(entity.B, entity.z, partial), 1, 0, 0);
        rotate(mix(entity.A, entity.y, partial) + 180, 0, 1, 0);
        translate(0, -eyes, 0);
        return true;
    }
    /** World position to {right, up, depth}: right and up reach from -1 to 1 on screen, depth is in blocks. */
    double[] project(double worldX, double worldY, double worldZ) {
        double[] in = {worldX - x, worldY - y, worldZ - z, 1}, out = new double[3];
        for (int row = 0; row < 3; row++) for (int column = 0; column < 4; column++) out[row] += view[column * 4 + row] * in[column];
        double depth = -out[2];
        return new double[]{out[0] * zoom / aspect / depth, out[1] * zoom / depth, depth};
    }
    double zoom() { return zoom; }
    /** The camera's right (0) or up (1) direction in the world. */
    double[] axis(int row) { return new double[]{view[row], view[4 + row], view[8 + row]}; }
    /** Where the camera is in the world: the view matrix only turns and moves, so its inverse is the transposed rotation. */
    double[] position() {
        double[] out = {x, y, z};
        for (int column = 0; column < 3; column++) for (int row = 0; row < 3; row++) out[column] -= view[column * 4 + row] * view[12 + row];
        return out;
    }
    private void hurt(pr entity, float partial) {
        if (entity.bn() <= 0) rotate(40 - 8000 / (entity.ax + partial + 200), 0, 0, 1);
        double time = entity.au - partial;
        if (time < 0 || entity.av <= 0) return;
        time /= entity.av;
        double strength = Math.sin(time * time * time * time * Math.PI);
        rotate(-entity.aw, 0, 1, 0); rotate(-strength * 14, 0, 0, 1); rotate(entity.aw, 0, 1, 0);
    }
    private void bob(wn player, float partial) {
        double walked = -(player.M + (player.M - player.L) * partial) * Math.PI;
        double yaw = mix(player.bn, player.bo, partial), pitch = mix(player.aE, player.aF, partial);
        translate(Math.sin(walked) * yaw * 0.5, -Math.abs(Math.cos(walked) * yaw), 0);
        rotate(Math.sin(walked) * yaw * 3, 0, 0, 1);
        rotate(Math.abs(Math.cos(walked - 0.2) * yaw) * 5, 1, 0, 0);
        rotate(pitch, 1, 0, 0);
    }
    /** Third person: walls behind the player pull the camera closer. */
    private double freeDistance(pk entity, double eyes, boolean front) {
        double yaw = Math.toRadians(entity.y), pitch = Math.toRadians(entity.z + (front ? 180 : 0)), distance = DISTANCE;
        double dx = -Math.sin(yaw) * Math.cos(pitch) * DISTANCE, dy = -Math.sin(pitch) * DISTANCE, dz = Math.cos(yaw) * Math.cos(pitch) * DISTANCE;
        for (int corner = 0; corner < 8; corner++) {
            double a = ((corner & 1) * 2 - 1) * 0.1, b = ((corner >> 1 & 1) * 2 - 1) * 0.1, c = ((corner >> 2 & 1) * 2 - 1) * 0.1;
            auh hit = minecraft.f.a(new aui(x + a, y + eyes + b, z + c), new aui(x - dx + a + c, y + eyes - dy + b, z - dz + c));
            if (hit != null) distance = Math.min(distance, hit.c.f(new aui(x, y + eyes, z)));
        }
        return distance;
    }
    private static double mix(double last, double now, float partial) { return last + (now - last) * partial; }
    private void translate(double dx, double dy, double dz) {
        for (int row = 0; row < 4; row++) view[12 + row] += view[row] * dx + view[4 + row] * dy + view[8 + row] * dz;
    }
    /** Like glRotate, around one of the three axes. */
    private void rotate(double degrees, int ax, int ay, int az) {
        double s = Math.sin(Math.toRadians(degrees)), c = Math.cos(Math.toRadians(degrees));
        int first = ax == 1 ? 4 : ay == 1 ? 8 : 0, second = ax == 1 ? 8 : ay == 1 ? 0 : 4;
        for (int row = 0; row < 4; row++) {
            double p = view[first + row], q = view[second + row];
            view[first + row] = p * c + q * s; view[second + row] = q * c - p * s;
        }
    }
}
