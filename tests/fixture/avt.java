public class avt {
    /** Messages shown in the chat window (printChatMessage). */
    public final java.util.List<String> messages = new java.util.ArrayList<>();
    /** Arrow-key history of the player's own input (addToSentMessages); alerts must never land here. */
    public final java.util.List<String> sentHistory = new java.util.ArrayList<>();
    /** Every line, newest first, as in the game. */
    private final java.util.List<ava> h = new java.util.ArrayList<>();
    private int j;
    /** Text of the chat window after the last time it was wrapped again. */
    public java.util.List<String> shown = new java.util.ArrayList<>();
    public void a(eu message) { messages.add(message.d()); h.add(0, new ava(7, message, 0)); }
    public void a(String message) { sentHistory.add(message); }
    public void b() { j = 0; shown = new java.util.ArrayList<>(); for (ava line : h) shown.add(line.a().d()); }
    public void b(int lines) { j += lines; }
    public int position() { return j; }
    public java.util.List<ava> lines() { return h; }
}
