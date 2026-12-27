public class bjl<T extends pr> extends biv<T> {
    /** canRenderName: vanilla hides invisible players, hidden team names and the viewer. */
    protected boolean a(T entity) { return !entity.nameHidden; }
}
