public class bdb extends adm {
    public auo board = new auo();
    /** rayTraceBlocks: null while nothing is in the way */
    public auh a(aui from, aui to) { return null; }
    /** For line-of-sight checks: a wall 5 blocks north of z = 100 that covers x above wallFrom. */
    public double wallFrom = Double.MAX_VALUE; public final afh wall = new afh();
    public auh a(aui from, aui to, boolean liquids, boolean onlySolid, boolean last) {
        if (from.c <= 95 || to.c >= 95) return null;
        double part = (95 - from.c) / (to.c - from.c), x = from.a + (to.a - from.a) * part;
        return x < wallFrom ? null : new auh(new aui(x, from.b + (to.b - from.b) * part, 95));
    }
    public alz p(cj at) { return () -> wall; }
    public auo Z() { return board; }
}
