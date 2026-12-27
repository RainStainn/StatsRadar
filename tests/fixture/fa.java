public class fa implements eu {
    private final String text;
    private final java.util.List<eu> siblings = new java.util.ArrayList<>();
    public fa(String text) { this.text = text; }
    public String d() { StringBuilder all = new StringBuilder(text); for (eu sibling : siblings) all.append(sibling.d()); return all.toString(); }
    public String c() { return d(); }
    public eu a(eu sibling) { siblings.add(sibling); return this; }
}
