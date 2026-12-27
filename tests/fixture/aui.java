public class aui {
    public final double a, b, c;
    public aui(double a, double b, double c) { this.a = a; this.b = b; this.c = c; }
    public double f(aui o) { return Math.sqrt((a - o.a) * (a - o.a) + (b - o.b) * (b - o.b) + (c - o.c) * (c - o.c)); }
}
