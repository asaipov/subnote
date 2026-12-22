import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

/** Seeded diagnostics. A counterexample is evidence of reachability, not prevalence. */
public final class PropertiesAudit {
    private static final Map<String, int[]> counts = new LinkedHashMap<>();
    private static void observe(String name, boolean holds) {
        int[] pair = counts.computeIfAbsent(name, k -> new int[2]);
        pair[0]++;
        if (holds) pair[1]++;
    }
    private static String token(Random rng, String chars, int length) {
        int[] alphabet = chars.codePoints().toArray();
        StringBuilder text = new StringBuilder();
        for (int i=0; i<length; i++) text.appendCodePoint(alphabet[rng.nextInt(alphabet.length)]);
        return text.toString();
    }
    private static void checkClick(String left, String selected, String right, String extra) {
        String shown = String.join(" ", left, selected, right);
        var flow = new Captions(Captions.Mode.BALANCED, s -> true, page -> {});
        flow.trackPaint(() -> false);
        flow.accept(Captions.Event.text(1, shown, "", true), 1);
        flow.tick(1001);
        flow.painted(shown, 1002, (a, b) -> true);
        String changed = extra + " " + shown;
        flow.accept(new Captions.Event(1, changed, "", true, true), 1100);
        if (!flow.transcript().equals(changed)) return;
        int offset = left.length() + 1;
        var anchor = flow.locate(shown, offset, offset + selected.length());
        var pick = anchor == null ? null : flow.selection(anchor, VideoLanguage.EN);
        observe("selection_after_insert.no_silent_substitution",
                pick == null || Study.key(pick.word()).equals(Study.key(selected)));
    }
    public static void main(String[] args) {
        var rng = new Random(args.length > 0 ? Long.parseLong(args[0]) : 750231L);
        for (String chars : List.of("abcdefghi", "абвгдежзи", "가나다라마바자", "ابتدركلمن", "αβγδεζηθι")) {
            for (int trial=0; trial<100; trial++) {
                String w = token(rng, chars, 3+rng.nextInt(9));
                String other = token(rng, chars, 4);
                String third = token(rng, chars, 5);
                String fourth = token(rng, chars, 3);
                if (w.equals(other)) continue;
                checkClick(other, w, third, fourth);
                String line = w + " " + other + " " + w;
                int at = line.lastIndexOf(w);
                var pick = Study.select(line, at, at+w.length(), VideoLanguage.EN);
                observe("selection.correct_second_occurrence", pick != null && pick.offset() == at &&
                        ContextMeaning.mask(pick).equals(line.substring(0,at)+"XYZ"));
                var only = new Study.Selection(w, w + " " + other + w, 0);
                observe("whole_token.not_repeated_inside_longer_token", !only.repeated());
                String decomposed = Normalizer.normalize(w, Normalizer.Form.NFD);
                if (!decomposed.equals(w))
                    observe("key.canonically_equivalent", Study.key(w).equals(Study.key(decomposed)));
                for (int i=1; i<w.length(); i++) {
                    String prefix = w.substring(0,i);
                    String group = i==1 ? "one" : (i+1==w.length() ? "missing_one" : "middle");
                    // Diagnostic, not an expectation that all prefixes should expand.
                    observe("expansion."+group, Nemotron.Publisher.complete(prefix,w).equals(w));
                }
                int limit = 16 + rng.nextInt(80);
                String text = (w + " " + third + " " + fourth + " ").repeat(12).strip();
                var pieces = Translations.chunks(text, limit);
                observe("chunk.byte_limit", pieces.stream().allMatch(p ->
                        !p.isBlank() && p.getBytes(StandardCharsets.UTF_8).length<=limit));
                observe("chunk.no_character_loss", String.join("",pieces).replace(" ","")
                        .equals(text.replace(" ","")));
            }
        }
        System.out.println("property\ttotal\tobserved_true");
        counts.forEach((name, pair) -> System.out.println(name+"\t"+pair[0]+"\t"+pair[1]));
    }
}
