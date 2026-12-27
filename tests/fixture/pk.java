public class pk {
    private final java.util.UUID id;
    public pk() { this(java.util.UUID.randomUUID()); }
    public pk(java.util.UUID id) { this.id = id; }
    public java.util.UUID aK() { return id; }
    public boolean sneaking, nameHidden;
    /** Render positions: last tick (P,Q,R) and current (s,t,u). */
    public double P, Q, R, s, t, u;
    public double p, q, r;
    /** yaw y/A and pitch z/B: current and last; distance walked M/L */
    public float y, z, A, B, L, M;
    public float aS() { return 1.62f; }
    /** height */
    public float K = 1.8f;
    /** Squared distance to the viewer. */
    public double distance = 400;
    public double h(pk other) { return distance; }
    public boolean av() { return sneaking; }
}
