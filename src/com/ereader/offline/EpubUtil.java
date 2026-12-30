package com.ereader.offline;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 纯 Java 的 epub 解析，不依赖 Android，方便在电脑上直接验证。 */
public final class EpubUtil {

    public static final class Parsed {
        public String text = "";
        public byte[] cover;
    }

    private EpubUtil() {}

    public static Parsed parse(ZipFile zip) throws IOException {
        Parsed out = new Parsed();
        String opfPath = findOpf(zip);
        String opf = opfPath == null ? null : readString(zip, opfPath);
        List<String> chapters = new ArrayList<String>();
        String base = "";

        if (opf != null) {
            base = dirOf(opfPath);
            Map<String, String> manifest = new LinkedHashMap<String, String>();
            for (String tag : allTags(opf, "item")) {
                String id = attr(tag, "id");
                String href = hrefOf(tag);
                if (id != null && href != null) manifest.put(id, href);
            }
            for (String tag : allTags(opf, "itemref")) {
                String idref = attr(tag, "idref");
                if (idref != null && manifest.containsKey(idref)) chapters.add(manifest.get(idref));
            }
            out.cover = findCoverBytes(zip, opf, base);
        }

        StringBuilder sb = new StringBuilder();
        for (String href : chapters) {
            byte[] data = readBytes(zip, base + href);
            if (data == null) continue;
            String txt = htmlToText(decode(data));
            if (txt.length() == 0) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(txt);
        }
        if (sb.length() == 0) sb = fallbackText(zip);
        out.text = sb.toString();
        return out;
    }

    /* ---------------- zip 小工具 ---------------- */

    private static String findOpf(ZipFile zip) throws IOException {
        byte[] container = readBytes(zip, "META-INF/container.xml");
        if (container != null) {
            Matcher m = Pattern.compile("(?is)full-path\\s*=\\s*[\"']([^\"']+\\.opf)[\"']")
                    .matcher(new String(container, StandardCharsets.UTF_8));
            if (m.find()) return m.group(1);
        }
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
            String name = e.nextElement().getName();
            if (name.toLowerCase().endsWith(".opf")) return name;
        }
        return null;
    }

    static byte[] readBytes(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null && name.startsWith("./")) entry = zip.getEntry(name.substring(2));
        if (entry == null) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry n = e.nextElement();
                if (n.getName().equalsIgnoreCase(name)) { entry = n; break; }
            }
        }
        if (entry == null || entry.isDirectory()) return null;
        InputStream in = zip.getInputStream(entry);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readString(ZipFile zip, String name) throws IOException {
        byte[] data = readBytes(zip, name);
        return data == null ? null : decode(data);
    }

    private static String dirOf(String path) {
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i + 1);
    }

    /* ---------------- 文本 / HTML ---------------- */

    /** 先按 UTF-8 严格解码，失败再试 GB18030（兼容 GBK）。 */
    public static String decode(byte[] data) {
        try {
            CharsetDecoder d = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return stripBom(d.decode(ByteBuffer.wrap(data)).toString());
        } catch (CharacterCodingException e) {
            try {
                return stripBom(Charset.forName("GB18030").decode(ByteBuffer.wrap(data)).toString());
            } catch (Exception ignored) {
                return new String(data, StandardCharsets.UTF_8);
            }
        }
    }

    private static String stripBom(String s) {
        return s.length() > 0 && s.charAt(0) == '\uFEFF' ? s.substring(1) : s;
    }

    static String htmlToText(String html) {
        String s = html;
        s = s.replaceAll("(?is)<head\\b.*?</head>", " ");
        s = s.replaceAll("(?is)<(script|style|svg|title)\\b.*?</\\1>", " ");
        s = s.replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</?(p|div|li|tr|blockquote|section|article|pre|table|ul|ol)\\b[^>]*>", "\n");
        s = s.replaceAll("(?i)<h[1-6]\\b[^>]*>", "\n\n");
        s = s.replaceAll("(?i)</h[1-6]>", "\n\n");
        s = s.replaceAll("(?s)<[^>]*>", "");
        s = unescapeEntities(s);
        s = s.replaceAll("[ \\t\\u00a0\\u3000]+\\n", "\n");
        s = s.replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }

    private static String unescapeEntities(String s) {
        String r = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&mdash;", "—").replace("&ndash;", "–").replace("&hellip;", "…")
                .replace("&ldquo;", "“").replace("&rdquo;", "”")
                .replace("&lsquo;", "‘").replace("&rsquo;", "’").replace("&amp;", "&");
        if (r.indexOf("&#") < 0) return r;
        StringBuffer sb = new StringBuffer();
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]+);").matcher(r);
        while (m.find()) {
            String rep;
            try {
                int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
                rep = new String(Character.toChars(cp));
            } catch (Exception e) {
                rep = m.group();
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static StringBuilder fallbackText(ZipFile zip) throws IOException {
        List<String> names = new ArrayList<String>();
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
            String name = e.nextElement().getName();
            String low = name.toLowerCase();
            if (low.endsWith(".xhtml") || low.endsWith(".html") || low.endsWith(".htm")) names.add(name);
        }
        Collections.sort(names);
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            byte[] data = readBytes(zip, name);
            if (data == null) continue;
            String txt = htmlToText(decode(data));
            if (txt.length() == 0) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(txt);
        }
        return sb;
    }

    /* ---------------- 封面 ---------------- */

    private static byte[] findCoverBytes(ZipFile zip, String opf, String base) throws IOException {
        List<String> items = allTags(opf, "item");
        String href = null;

        for (String t : items) {
            String props = attr(t, "properties");
            if (props != null && props.toLowerCase().contains("cover-image")) { href = hrefOf(t); break; }
        }
        if (href == null) {
            Matcher m = Pattern.compile("(?is)<meta\\b[^>]*\\bname\\s*=\\s*[\"']cover[\"'][^>]*>").matcher(opf);
            if (m.find()) {
                String id = attr(m.group(), "content");
                if (id != null) {
                    for (String t : items) {
                        if (id.equals(attr(t, "id"))) { href = hrefOf(t); break; }
                    }
                }
            }
        }
        if (href == null) {
            for (String t : items) {
                String mt = attr(t, "media-type");
                String h = hrefOf(t);
                String id = attr(t, "id");
                if (mt == null || h == null || !mt.toLowerCase().startsWith("image/")) continue;
                if (h.toLowerCase().contains("cover") || (id != null && id.toLowerCase().contains("cover"))) {
                    href = h;
                    break;
                }
            }
        }
        if (href != null) {
            byte[] data = readBytes(zip, base + href);
            if (data == null) data = readBytes(zip, href);
            if (data != null) return data;
        }
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
            String name = e.nextElement().getName();
            if (Pattern.compile("(?i)(^|/)cover\\.(jpe?g|png|gif|webp|bmp)$").matcher(name).find()) {
                byte[] data = readBytes(zip, name);
                if (data != null) return data;
            }
        }
        return null;
    }

    /* ---------------- XML 属性 ---------------- */

    static List<String> allTags(String xml, String tag) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("(?is)<" + tag + "\\b[^>]*>").matcher(xml);
        while (m.find()) out.add(m.group());
        return out;
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("(?i)\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").matcher(tag);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    private static String hrefOf(String tag) {
        String h = attr(tag, "href");
        if (h == null) return null;
        int hash = h.indexOf('#');
        if (hash >= 0) h = h.substring(0, hash);
        if (h.indexOf('%') >= 0) {
            try {
                h = java.net.URLDecoder.decode(h, "UTF-8");
            } catch (Exception ignored) {
            }
        }
        return h;
    }
}
