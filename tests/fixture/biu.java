/** RenderManager: hands out one renderer; the test checks that it is never replaced. */
public class biu {
    private bln m = new bln();
    /** livingPlayer: the viewer */
    public pk c;
    /** viewerPos */
    public double h, i, j;
    public bln renderer() { return m; }
    @SuppressWarnings("unchecked")
    public <T extends pk> biv<T> a(pk entity) { return (biv<T>) (biv<?>) m; }
}
