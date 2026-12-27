public interface eu {
    String d();
    /** getUnformattedText */
    default String c() { return d(); }
    /** appendSibling */
    default eu a(eu sibling) { throw new UnsupportedOperationException(); }
}
