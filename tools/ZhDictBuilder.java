import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;

/**
 * Builds the Chinese pinyin dictionary for Claude IME.
 *
 *   java -Dfile.encoding=UTF-8 tools/ZhDictBuilder.java _data/zh app/src/main/assets
 *
 * Inputs (_data/zh): jieba dict.txt (MIT, word frequencies), mozillazg pinyin-data pinyin.txt and
 * phrase-pinyin-data large_pinyin.txt (MIT, readings), OpenCC STCharacters/STPhrases (Apache-2.0).
 *
 * zh.dic layout (big endian):
 *   'ZHP1', N, keyPoolBytes, wordPoolChars, sylBytesLen, syllables (ASCII, '\n'-separated, padded to 4)
 *   N records × 12 bytes: keyOff int, wordOff int, keyLen u8, wordLen u8, cost u16
 *     sorted by abbreviation (first letter of every syllable), then cost, then key
 *   key pool (ASCII "ni'hao", padded to 2), word pool (UTF-16)
 * zh_t.txt: simplified → traditional (OpenCC phrases first, then characters), "s\tt" per line.
 */
public class ZhDictBuilder {
    record Rec(String key, String word, long freq) {}

    static boolean isHan(int c) { return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF); }

    static String norm(String py) {
        String s = Normalizer.normalize(py.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        s = s.replace("ü", "v");
        s = s.replaceAll("\\p{M}", "");
        return s;
    }

    public static void main(String[] a) throws Exception {
        Path in = Paths.get(a[0]), out = Paths.get(a[1]);
        // character readings
        Map<Character, List<String>> charPy = new HashMap<>();
        for (String l : Files.readAllLines(in.resolve("pinyin.txt"), StandardCharsets.UTF_8)) {
            if (l.startsWith("#") || !l.startsWith("U+")) continue;
            int colon = l.indexOf(':');
            int cp = Integer.parseInt(l.substring(2, colon), 16);
            if (!isHan(cp)) continue;
            String rest = l.substring(colon + 1);
            int hash = rest.indexOf('#'); if (hash >= 0) rest = rest.substring(0, hash);
            List<String> rs = new ArrayList<>();
            for (String r : rest.split(",")) { String n = norm(r); if (n.matches("[a-z]{1,6}") && !rs.contains(n)) rs.add(n); }
            if (!rs.isEmpty()) charPy.put((char) cp, rs);
        }
        Set<String> syllables = new TreeSet<>();
        for (List<String> rs : charPy.values()) syllables.addAll(rs);
        // phrase readings
        Map<String, String> phrasePy = new HashMap<>(1 << 19);
        for (String l : Files.readAllLines(in.resolve("large_pinyin.txt"), StandardCharsets.UTF_8)) {
            if (l.startsWith("#")) continue;
            int colon = l.indexOf(':'); if (colon < 0) continue;
            String w = l.substring(0, colon).trim();
            String[] ps = l.substring(colon + 1).trim().split("\\s+");
            if (ps.length != w.length()) continue;
            StringBuilder k = new StringBuilder();
            boolean ok = true;
            for (String p : ps) { String n = norm(p); if (!syllables.contains(n)) { ok = false; break; } if (k.length() > 0) k.append('\''); k.append(n); }
            if (ok) phrasePy.put(w, k.toString());
        }
        // words with frequencies
        Map<String, Long> wordFreq = new HashMap<>(1 << 19);
        for (String l : Files.readAllLines(in.resolve("jieba_dict.txt"), StandardCharsets.UTF_8)) {
            String[] f = l.trim().split("\\s+");
            if (f.length < 2) continue;
            String w = f[0];
            if (w.isEmpty() || w.length() > 8 || !w.chars().allMatch(ZhDictBuilder::isHan)) continue;
            long fr; try { fr = Long.parseLong(f[1]); } catch (NumberFormatException e) { continue; }
            wordFreq.merge(w, fr, Math::max);
        }
        Map<String, Rec> recs = new HashMap<>(1 << 20);
        java.util.function.Consumer<Rec> add = r -> recs.merge(r.key + "\u0000" + r.word, r, (x, y) -> x.freq >= y.freq ? x : y);
        int fromPhrase = 0, fromChars = 0, skipped = 0;
        for (var e : wordFreq.entrySet()) {
            String w = e.getKey();
            if (w.length() == 1) continue;
            String key = phrasePy.get(w);
            if (key != null) fromPhrase++;
            else {
                StringBuilder k = new StringBuilder();
                for (char c : w.toCharArray()) {
                    List<String> rs = charPy.get(c);
                    if (rs == null) { k = null; break; }
                    if (k.length() > 0) k.append('\'');
                    k.append(rs.get(0));
                }
                if (k == null) { skipped++; continue; }
                key = k.toString(); fromChars++;
            }
            add.accept(new Rec(key, w, e.getValue()));
        }
        for (var e : charPy.entrySet()) {
            String w = String.valueOf(e.getKey());
            long base = Math.max(1, wordFreq.getOrDefault(w, 1L));
            List<String> rs = e.getValue();
            for (int i = 0; i < rs.size(); i++) add.accept(new Rec(rs.get(i), w, Math.max(1, i == 0 ? base : base / (3L * i))));
        }
        double total = 0; for (Rec r : recs.values()) total += r.freq;
        List<Rec> list = new ArrayList<>(recs.values());
        final double tot = total;
        java.util.function.ToIntFunction<Rec> cost = r -> (int) Math.min(65535, Math.round(-Math.log(r.freq / tot) * 100));
        Comparator<Rec> cmp = Comparator.comparing((Rec r) -> abbr(r.key)).thenComparingInt(cost).thenComparing(Rec::key);
        list.sort(cmp);

        ByteArrayOutputStream keyPool = new ByteArrayOutputStream();
        StringBuilder wordPool = new StringBuilder();
        Map<String, Integer> keyOffs = new HashMap<>();
        ByteArrayOutputStream recBytes = new ByteArrayOutputStream();
        DataOutputStream rd = new DataOutputStream(recBytes);
        for (Rec r : list) {
            Integer ko = keyOffs.get(r.key);
            if (ko == null) { ko = keyPool.size(); keyOffs.put(r.key, ko); keyPool.write(r.key.getBytes(StandardCharsets.US_ASCII)); }
            if (r.key.length() > 255 || r.word.length() > 255) throw new IllegalStateException(r.toString());
            rd.writeInt(ko);
            rd.writeInt(wordPool.length());
            rd.writeByte(r.key.length());
            rd.writeByte(r.word.length());
            rd.writeShort(cost.applyAsInt(r));
            wordPool.append(r.word);
        }
        if ((keyPool.size() & 1) == 1) keyPool.write(0);
        byte[] syl = String.join("\n", syllables).getBytes(StandardCharsets.US_ASCII);
        int sylPadded = (syl.length + 3) & ~3;
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(out.resolve("zh.dic")), 1 << 20))) {
            o.writeInt(0x5A485031); // ZHP1
            o.writeInt(list.size());
            o.writeInt(keyPool.size());
            o.writeInt(wordPool.length());
            o.writeInt(syl.length);
            o.write(syl); for (int i = syl.length; i < sylPadded; i++) o.writeByte(0);
            recBytes.writeTo(o);
            keyPool.writeTo(o);
            for (int i = 0; i < wordPool.length(); i++) o.writeChar(wordPool.charAt(i));
        }
        System.out.printf("zh: %d records (%d phrase readings, %d char-derived, %d skipped), %d syllables, keys %d B, words %d chars, %d bytes%n",
            list.size(), fromPhrase, fromChars, skipped, syllables.size(), keyPool.size(), wordPool.length(), Files.size(out.resolve("zh.dic")));

        // simplified → traditional
        // Taiwan-standard character variants (OpenCC TWVariants: 裏→裡, 爲→為, 着→著 …)
        Map<Character, Character> tw = new HashMap<>();
        for (String l : Files.readAllLines(in.resolve("TWVariants.txt"), StandardCharsets.UTF_8)) {
            String[] p = l.split("\t");
            if (p.length < 2 || l.startsWith("#") || p[0].length() != 1) continue;
            String v = p[1].split(" ")[0];
            if (v.length() == 1 && v.charAt(0) != p[0].charAt(0)) tw.put(p[0].charAt(0), v.charAt(0));
        }
        try (BufferedWriter w = Files.newBufferedWriter(out.resolve("zh_t.txt"), StandardCharsets.UTF_8)) {
            int n = 0;
            for (String f : List.of("STPhrases.txt", "STCharacters.txt")) {
                for (String l : Files.readAllLines(in.resolve(f), StandardCharsets.UTF_8)) {
                    String[] p = l.split("\t");
                    if (p.length < 2) continue;
                    // 台 stays 台 on its own (台灣); phrases such as 台风→颱風 still convert
                    if (p[0].equals("台")) continue;
                    StringBuilder tb = new StringBuilder(p[1].split(" ")[0]);
                    for (int i = 0; i < tb.length(); i++) {
                        Character r = tw.get(tb.charAt(i)); if (r != null) tb.setCharAt(i, r);
                        if (tb.length() == p[0].length() && p[0].charAt(i) == '台' && tb.charAt(i) == '臺') tb.setCharAt(i, '台');
                    }
                    String t = tb.toString();
                    if (t.equals(p[0])) continue;
                    w.write(p[0]); w.write('\t'); w.write(t); w.write('\n'); n++;
                }
            }
            System.out.printf("zh_t: %d mappings%n", n);
        }
    }

    static String abbr(String key) {
        StringBuilder b = new StringBuilder();
        for (String s : key.split("'")) b.append(s.charAt(0));
        return b.toString();
    }
}
