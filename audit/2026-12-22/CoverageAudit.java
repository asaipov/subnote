import java.nio.file.*;
import java.util.*;

/** One reference per FLEURS id. A position is a selectable whitespace token. */
public class CoverageAudit {
    public static void main(String[] args) throws Exception {
        Path input = Path.of(args[0]);
        System.out.println("language\tlines\tpositions\tlookup\tmultiple_choices\trepeated\tunique_whole_token_marked_repeated");
        for (var lang : VideoLanguage.values()) {
            var excluded = new HashSet<String>();
            for (String line : Files.readAllLines(Path.of("tests/fleurs-results.tsv"))) {
                String[] row = line.split("\t");
                if (row[0].equals(lang.name())) excluded.add(row[1]);
            }
            String name = switch (lang) {
                case EN -> "en_us";
                case DE -> "de_de";
                case KO -> "ko_kr";
            };
            int lines=0, total=0, known=0, many=0, repeated=0, partial=0;
            for (String line : Files.readAllLines(input.resolve(name+".tsv"))) {
                String[] cols = line.split("\t");
                if (!excluded.add(cols[0])) continue;
                lines++;
                String text = Study.clean(cols[3]);
                String[] words = text.split(" ");
                var keys = Arrays.stream(words).map(Study::key).toList();
                int offset = 0;
                for (String w : words) {
                    var pick = Study.select(text, offset, offset+w.length(), lang);
                    offset += w.length()+1;
                    if (pick == null) continue;
                    total++;
                    String value = lang.lookup(pick);
                    if (!value.isBlank()) known++;
                    if (ContextMeaning.rank(pick,value,lang.alternatives(pick),"").choices().size()>=2) many++;
                    if (pick.repeated()) {
                        repeated++;
                        if (Collections.frequency(keys, Study.key(w))==1) partial++;
                    }
                }
            }
            System.out.printf("%s\t%d\t%d\t%d\t%d\t%d\t%d%n", lang, lines, total, known, many, repeated, partial);
        }
    }
}
