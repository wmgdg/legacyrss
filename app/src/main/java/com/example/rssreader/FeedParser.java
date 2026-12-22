package com.example.rssreader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UnsupportedEncodingException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;

/** RSS 2.0 と Atom 1.0 のパーサ。 */
public final class FeedParser {
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final String CONTENT = "http://purl.org/rss/1.0/modules/content/";
    private static final int MAX_ITEMS = 100;
    private static final Pattern ENCODING =
            Pattern.compile("<\\?xml[^>]*encoding\\s*=\\s*[\"']([A-Za-z0-9._\\-]+)[\"']");

    public static List<FeedItem> parse(byte[] data, String headerCharset, String baseUrl)
            throws XmlPullParserException, IOException {
        // Expat 版 (Xml.newPullParser) は Shift_JIS 等を扱えないため、
        // こちらで文字コードを判定して Reader を渡す。
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser parser = factory.newPullParser();
        parser.setInput(openReader(data, headerCharset));

        int event = parser.getEventType();
        while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
            event = parser.next();
        }
        if (event == XmlPullParser.END_DOCUMENT) {
            throw new XmlPullParserException("XMLが空です");
        }
        boolean atom;
        if ("rss".equals(parser.getName())) {
            atom = false;
        } else if ("feed".equals(parser.getName()) && ATOM.equals(parser.getNamespace())) {
            atom = true;
        } else {
            throw new XmlPullParserException("RSS 2.0 / Atom ではありません: " + parser.getName());
        }

        String itemTag = atom ? "entry" : "item";
        List<FeedItem> items = new ArrayList<FeedItem>();
        while (items.size() < MAX_ITEMS) {
            event = parser.next();
            if (event == XmlPullParser.END_DOCUMENT) {
                if (parser.getDepth() > 0) {
                    throw new XmlPullParserException("XMLが途中で切れています");
                }
                break;
            }
            if (event == XmlPullParser.START_TAG && itemTag.equals(parser.getName())
                    && isFeedNamespace(parser.getNamespace(), atom)) {
                items.add(readItem(parser, atom, baseUrl));
            }
        }
        return items;
    }

    private static boolean isFeedNamespace(String ns, boolean atom) {
        return atom ? ATOM.equals(ns) : (ns == null || ns.length() == 0);
    }

    private static FeedItem readItem(XmlPullParser p, boolean atom, String baseUrl)
            throws XmlPullParserException, IOException {
        FeedItem item = new FeedItem();
        String summary = "";
        String content = "";
        String published = "";
        String updated = "";
        String guid = "";
        int depth = p.getDepth();

        while (true) {
            int event = p.next();
            if (event == XmlPullParser.END_DOCUMENT) {
                throw new XmlPullParserException("XMLが途中で切れています");
            }
            if (event == XmlPullParser.END_TAG && p.getDepth() == depth) {
                break;
            }
            if (event != XmlPullParser.START_TAG) {
                continue;
            }
            String name = p.getName();
            String ns = p.getNamespace();
            if (CONTENT.equals(ns) && "encoded".equals(name)) {
                content = readText(p);
            } else if (!isFeedNamespace(ns, atom)) {
                skip(p); // media:title などの拡張要素は無視
            } else if ("title".equals(name)) {
                item.title = readText(p);
            } else if ("link".equals(name)) {
                if (atom) {
                    String rel = p.getAttributeValue(null, "rel");
                    String href = p.getAttributeValue(null, "href");
                    if (href != null && (rel == null || "alternate".equals(rel))
                            && item.link.length() == 0) {
                        item.link = href;
                    }
                    skip(p);
                } else {
                    item.link = readText(p);
                }
            } else if ("guid".equals(name)) {
                boolean permaLink = !"false".equals(p.getAttributeValue(null, "isPermaLink"));
                String value = readText(p);
                if (permaLink && value.startsWith("http")) {
                    guid = value;
                }
            } else if ("description".equals(name) || "summary".equals(name)) {
                summary = readText(p);
            } else if ("content".equals(name)) {
                content = readText(p);
            } else if ("pubDate".equals(name) || "published".equals(name)) {
                published = readText(p);
            } else if ("updated".equals(name)) {
                updated = readText(p);
            } else {
                skip(p);
            }
        }
        if (item.link.length() == 0) {
            item.link = guid;
        }
        item.link = resolve(baseUrl, item.link);
        item.date = published.length() > 0 ? published : updated;
        item.body = content.length() > 0 ? content : summary;
        return item;
    }

    /** 現在の要素内の全テキストを連結して返す (Atom の type="xhtml" にも対応)。 */
    private static String readText(XmlPullParser p) throws XmlPullParserException, IOException {
        StringBuilder sb = new StringBuilder();
        int depth = p.getDepth();
        while (true) {
            int event = p.next();
            if (event == XmlPullParser.TEXT) {
                sb.append(p.getText());
            } else if (event == XmlPullParser.END_TAG) {
                if (p.getDepth() == depth) {
                    return sb.toString().trim();
                }
                sb.append(' ');
            } else if (event == XmlPullParser.END_DOCUMENT) {
                throw new XmlPullParserException("XMLが途中で切れています");
            }
        }
    }

    private static void skip(XmlPullParser p) throws XmlPullParserException, IOException {
        readText(p);
    }

    private static String resolve(String base, String link) {
        if (link.length() == 0) {
            return "";
        }
        try {
            return new URL(new URL(base), link).toString();
        } catch (MalformedURLException e) {
            return link;
        }
    }

    /** 優先順: BOM → XML宣言 → HTTPヘッダ → UTF-8 */
    private static Reader openReader(byte[] data, String headerCharset)
            throws UnsupportedEncodingException {
        int offset = 0;
        String charset = null;
        if (data.length >= 3 && data[0] == (byte) 0xEF && data[1] == (byte) 0xBB
                && data[2] == (byte) 0xBF) {
            charset = "UTF-8";
            offset = 3;
        } else if (data.length >= 2 && data[0] == (byte) 0xFE && data[1] == (byte) 0xFF) {
            charset = "UTF-16BE";
            offset = 2;
        } else if (data.length >= 2 && data[0] == (byte) 0xFF && data[1] == (byte) 0xFE) {
            charset = "UTF-16LE";
            offset = 2;
        } else {
            String head = new String(data, 0, Math.min(data.length, 200), "ISO-8859-1");
            Matcher m = ENCODING.matcher(head);
            if (m.find()) {
                charset = m.group(1);
            }
        }
        if (charset == null) {
            charset = headerCharset;
        }
        if (charset == null || !isSupported(charset)) {
            charset = "UTF-8";
        }
        String lower = charset.toLowerCase(Locale.US);
        if ((lower.equals("shift_jis") || lower.equals("x-sjis")) && isSupported("windows-31j")) {
            charset = "windows-31j"; // 丸数字などの機種依存文字対策
        }
        return new InputStreamReader(
                new ByteArrayInputStream(data, offset, data.length - offset), charset);
    }

    private static boolean isSupported(String name) {
        try {
            return Charset.isSupported(name);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
