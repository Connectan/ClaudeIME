import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Builds Claude IME's binary assets from the Mozc OSS dictionary, Unicode emoji data,
 * CLDR Japanese emoji annotations and an English frequency list.
 *
 * Usage: java DictBuilder.java <dataDir> <assetsOutDir>
 */
public class DictBuilder {
    static final int MAGIC = 0x43494D31; // "CIM1"

    record Entry(String reading, String surface, int lid, int rid, int cost) {}

    public static void main(String[] args) throws Exception {
        Path data = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        Files.createDirectories(out);
        buildDictionary(data, out);
        buildConnection(data, out);
        buildPos(data, out);
        buildEmoji(data, out);
        buildEnglish(data, out);
        System.out.println("done");
    }

    static String toKatakana(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c >= 0x3041 && c <= 0x3096) b.append((char) (c + 0x60)); else b.append(c);
        }
        return b.toString();
    }

    static void buildDictionary(Path data, Path out) throws IOException {
        Map<String, List<Entry>> map = new HashMap<>(1 << 21);
        int total = 0, skipped = 0;
        for (int i = 0; i <= 9; i++) {
            Path p = data.resolve("dictionary0" + i + ".txt");
            try (BufferedReader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] f = line.split("\t");
                    if (f.length < 5) continue;
                    String reading = f[0];
                    if (reading.isEmpty() || reading.length() > 40) { skipped++; continue; }
                    int cost = Integer.parseInt(f[3]);
                    if (cost > 32000) cost = 32000;
                    if (cost < 0) cost = 0;
                    String surface = f[4];
                    if (surface.isEmpty() || surface.length() > 60) { skipped++; continue; }
                    map.computeIfAbsent(reading, k -> new ArrayList<>(2))
                       .add(new Entry(reading, surface, Integer.parseInt(f[1]), Integer.parseInt(f[2]), cost));
                    total++;
                }
            }
        }
        // Dedupe identical (surface, lid, rid) keeping the lowest cost; sort by cost.
        List<String> readings = new ArrayList<>(map.keySet());
        Collections.sort(readings);
        StringBuilder pool = new StringBuilder(1 << 24);
        int R = readings.size();
        int[] rOff = new int[R];
        short[] rLen = new short[R];
        int[] eStart = new int[R + 1];
        ByteArrayOutputStream entryBytes = new ByteArrayOutputStream(1 << 24);
        DataOutputStream ed = new DataOutputStream(entryBytes);
        int E = 0;
        int maxLen = 0;
        for (int ri = 0; ri < R; ri++) {
            String reading = readings.get(ri);
            maxLen = Math.max(maxLen, reading.length());
            rOff[ri] = pool.length();
            rLen[ri] = (short) reading.length();
            pool.append(reading);
            eStart[ri] = E;
            List<Entry> list = map.get(reading);
            list.sort(Comparator.comparingInt(Entry::cost));
            Set<String> seen = new HashSet<>();
            String kata = toKatakana(reading);
            for (Entry e : list) {
                String key = e.surface + "\u0000" + e.lid + "\u0000" + e.rid;
                if (!seen.add(key)) continue;
                int so; int sl;
                if (e.surface.equals(reading)) { so = -1; sl = 0; }
                else if (e.surface.equals(kata)) { so = -2; sl = 0; }
                else { so = pool.length(); sl = e.surface.length(); pool.append(e.surface); }
                ed.writeInt(so);
                ed.writeShort(sl);
                ed.writeShort(e.lid);
                ed.writeShort(e.rid);
                ed.writeShort(e.cost);
                E++;
            }
        }
        eStart[R] = E;
        ed.flush();
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(out.resolve("sys.dic")), 1 << 20))) {
            o.writeInt(MAGIC);
            o.writeInt(R);
            o.writeInt(E);
            o.writeInt(pool.length());
            o.writeInt(maxLen);
            for (int v : rOff) o.writeInt(v);
            for (short v : rLen) o.writeShort(v);
            if ((R & 1) == 1) o.writeShort(0); // align to 4
            for (int v : eStart) o.writeInt(v);
            entryBytes.writeTo(o);
            for (int i = 0; i < pool.length(); i++) o.writeChar(pool.charAt(i));
        }
        System.out.printf("dict: %d lines, %d skipped, %d readings, %d entries, pool %d chars, maxLen %d%n",
                total, skipped, R, E, pool.length(), maxLen);
    }

    static void buildConnection(Path data, Path out) throws IOException {
        try (BufferedReader r = Files.newBufferedReader(data.resolve("connection_single_column.txt"));
             DataOutputStream o = new DataOutputStream(new BufferedOutputStream(
                     Files.newOutputStream(out.resolve("conn.bin")), 1 << 20))) {
            int n = Integer.parseInt(r.readLine().trim());
            o.writeInt(n);
            String line;
            long count = 0;
            int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                int c = Integer.parseInt(line);
                min = Math.min(min, c); max = Math.max(max, c);
                if (c > 32000) c = 32000;
                if (c < -32000) c = -32000;
                if (count == 0) c = 0;
                o.writeShort(c);
                count++;
            }
            System.out.printf("conn: n=%d count=%d (expected %d) min=%d max=%d%n", n, count, (long) n * n, min, max);
        }
    }

    // Flags per POS id: 1=function word (attaches to previous segment), 2=prefix,
    // 4=content word usable for prediction, 8=symbol, 16=number, 32=noun, 64=verb-ish (inflecting)
    static void buildPos(Path data, Path out) throws IOException {
        List<String> lines = Files.readAllLines(data.resolve("id.def"), StandardCharsets.UTF_8);
        int maxId = 0;
        Map<Integer, String> defs = new HashMap<>();
        for (String l : lines) {
            int sp = l.indexOf(' ');
            if (sp < 0) continue;
            int id = Integer.parseInt(l.substring(0, sp));
            defs.put(id, l.substring(sp + 1));
            maxId = Math.max(maxId, id);
        }
        byte[] flags = new byte[maxId + 1];
        int nounId = -1, numberId = -1;
        for (var en : defs.entrySet()) {
            String d = en.getValue();
            String[] f = d.split(",");
            int fl = 0;
            String p0 = f[0], p1 = f.length > 1 ? f[1] : "";
            if (p0.equals("助詞") || p0.equals("助動詞")) fl |= 1;
            else if (p1.equals("接尾") || p1.equals("非自立")) fl |= 1;
            else if (p0.equals("記号")) fl |= 1 | 8;
            else if (p0.equals("接頭詞")) fl |= 2;
            else if (p0.equals("BOS/EOS")) fl |= 0;
            else fl |= 4;
            if (p0.equals("名詞")) fl |= 32;
            if (p0.equals("名詞") && p1.equals("数")) fl |= 16;
            if (p0.equals("動詞") || p0.equals("形容詞")) fl |= 64;
            // 128 = inflected non-dictionary form (連用形, 未然形 …): not useful as a standalone prediction
            if ((p0.equals("動詞") || p0.equals("形容詞") || p0.equals("助動詞")) && f.length > 5
                    && !f[5].equals("基本形") && !f[5].equals("*")) fl |= 128;
            flags[en.getKey()] = (byte) fl;
            if (d.equals("名詞,一般,*,*,*,*,*")) nounId = en.getKey();
            if (d.startsWith("名詞,数,*,*,*,*,*")) numberId = en.getKey();
        }
        try (DataOutputStream o = new DataOutputStream(Files.newOutputStream(out.resolve("pos.bin")))) {
            o.writeInt(flags.length);
            o.writeShort(nounId);
            o.writeShort(numberId < 0 ? nounId : numberId);
            o.write(flags);
        }
        System.out.printf("pos: %d ids, noun=%d number=%d%n", flags.length, nounId, numberId);
    }

    static boolean isModifier(int cp) { return cp >= 0x1F3FB && cp <= 0x1F3FF; }

    static String stripModifiers(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().filter(cp -> !isModifier(cp)).forEach(b::appendCodePoint);
        return b.toString();
    }

    static String norm(String s) { return s.replace("️", ""); }

    static void buildEmoji(Path data, Path out) throws IOException {
        List<String> lines = Files.readAllLines(data.resolve("emoji-test.txt"), StandardCharsets.UTF_8);
        Pattern p = Pattern.compile("^([0-9A-F ]+?)\\s*;\\s*fully-qualified\\s*#\\s*(\\S+)\\s+E[0-9.]+\\s+(.*)$");
        LinkedHashMap<String, List<String[]>> groups = new LinkedHashMap<>(); // group -> [emoji, name]
        Map<String, List<String>> variants = new HashMap<>();
        String group = null;
        for (String l : lines) {
            if (l.startsWith("# group:")) { group = l.substring(8).trim(); continue; }
            if (group == null || group.equals("Component")) continue;
            Matcher m = p.matcher(l);
            if (!m.matches()) continue;
            String emoji = m.group(2);
            String name = m.group(3).trim();
            boolean hasMod = emoji.codePoints().anyMatch(DictBuilder::isModifier);
            if (hasMod) {
                variants.computeIfAbsent(stripModifiers(emoji), k -> new ArrayList<>()).add(emoji);
                continue;
            }
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(new String[]{emoji, name});
        }
        // Japanese keywords
        Map<String, LinkedHashSet<String>> kw = new HashMap<>();
        for (String fn : new String[]{"ann-ja.json", "ann-ja-derived.json"}) {
            Path f = data.resolve(fn);
            if (!Files.exists(f)) continue;
            parseAnnotations(Files.readString(f, StandardCharsets.UTF_8), kw);
        }
        int count = 0;
        try (BufferedWriter w = Files.newBufferedWriter(out.resolve("emoji.txt"), StandardCharsets.UTF_8)) {
            for (var g : groups.entrySet()) {
                w.write("#" + g.getKey() + "\n");
                for (String[] e : g.getValue()) {
                    List<String> v = variants.getOrDefault(e[0], variants.getOrDefault(norm(e[0]), List.of()));
                    LinkedHashSet<String> k = kw.getOrDefault(norm(e[0]), new LinkedHashSet<>());
                    w.write(e[0] + "\t" + e[1] + "\t" + String.join(" ", v) + "\t" + String.join("|", k) + "\n");
                    count++;
                }
            }
        }
        System.out.printf("emoji: %d base emoji, %d groups, %d with ja keywords%n", count, groups.size(), kw.size());
    }

    /** Minimal parser for the CLDR annotations JSON: "emoji": { "default": [...], "tts": [...] } */
    static void parseAnnotations(String json, Map<String, LinkedHashSet<String>> kw) {
        int i = json.indexOf("\"annotations\"", json.indexOf("\"annotations\"") + 1);
        if (i < 0) return;
        Pattern entry = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)+)\"\\s*:\\s*\\{(.*?)\\}", Pattern.DOTALL);
        Pattern str = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher m = entry.matcher(json);
        m.region(i, json.length());
        while (m.find()) {
            String key = unescape(m.group(1));
            if (key.equals("identity")) continue;
            String body = m.group(2);
            LinkedHashSet<String> set = kw.computeIfAbsent(norm(key), k -> new LinkedHashSet<>());
            Matcher s = str.matcher(body);
            while (s.find()) {
                String v = unescape(s.group(1));
                if (v.equals("default") || v.equals("tts") || v.isEmpty()) continue;
                for (String part : v.split("[ 　]")) if (!part.isEmpty() && !part.contains("|")) set.add(part);
            }
        }
    }

    static String unescape(String s) {
        if (!s.contains("\\")) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == 'u') { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                else b.append(n);
            } else b.append(c);
        }
        return b.toString();
    }

    static void buildEnglish(Path data, Path out) throws IOException {
        List<String> lines = Files.readAllLines(data.resolve("en_50k.txt"), StandardCharsets.UTF_8);
        Pattern ok = Pattern.compile("^[a-z]+('[a-z]+)?$");
        int n = 0;
        try (BufferedWriter w = Files.newBufferedWriter(out.resolve("en.txt"), StandardCharsets.UTF_8)) {
            for (String l : lines) {
                String[] f = l.trim().split(" ");
                if (f.length != 2) continue;
                String word = f[0];
                if (!ok.matcher(word).matches() || word.length() > 20) continue;
                if (word.length() == 1 && !word.equals("a") && !word.equals("i")) continue;
                if (word.equals("i")) word = "I";
                if (word.startsWith("i'")) word = "I" + word.substring(1);
                w.write(word + "\t" + f[1] + "\n");
                if (++n >= 40000) break;
            }
        }
        System.out.printf("english: %d words%n", n);
    }
}
