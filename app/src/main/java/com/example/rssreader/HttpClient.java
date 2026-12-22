package com.example.rssreader;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import legacy.bc.tls.TlsClientProtocol;

/** GET 専用の小さな HTTP/1.1 クライアント。 */
public final class HttpClient {
    private static final int TIMEOUT_MS = 20000;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final int MAX_LINE = 8192;
    private static final int MAX_HEADERS = 100;

    public static final class Response {
        public byte[] body;
        public String charset;
        public String url;
    }

    private final TrustStore store;

    public HttpClient(TrustStore store) {
        this.store = store;
    }

    public Response get(String address) throws IOException {
        URL url = new URL(address);
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            Map<String, String> headers = new HashMap<String, String>();
            int[] status = new int[1];
            byte[] body = request(url, status, headers);

            int code = status[0];
            if (code == 200) {
                Response r = new Response();
                r.body = "gzip".equalsIgnoreCase(headers.get("content-encoding"))
                        ? readAll(new GZIPInputStream(new ByteArrayInputStream(body))) : body;
                r.charset = charsetOf(headers.get("content-type"));
                r.url = url.toString();
                return r;
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = headers.get("location");
                if (location == null) {
                    throw new IOException("リダイレクト先がありません");
                }
                URL next = new URL(url, location);
                if ("https".equalsIgnoreCase(url.getProtocol())
                        && !"https".equalsIgnoreCase(next.getProtocol())) {
                    throw new IOException("HTTPSからHTTPへのリダイレクトは拒否しました");
                }
                url = next;
                continue;
            }
            throw new IOException("HTTP " + code);
        }
        throw new IOException("リダイレクトが多すぎます");
    }

    /** 1回のリクエスト。200 の場合のみ本文を返す。 */
    private byte[] request(URL url, int[] status, Map<String, String> headers) throws IOException {
        String scheme = url.getProtocol().toLowerCase(Locale.US);
        boolean https = "https".equals(scheme);
        if (!https && !"http".equals(scheme)) {
            throw new IOException("http/https 以外は使えません");
        }
        String host = url.getHost();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.indexOf(':') < 0) {
            host = IDN.toASCII(host); // 日本語ドメイン対応
        }
        if (!host.matches("[A-Za-z0-9._:\\-]+")) {
            throw new IOException("ホスト名が不正です");
        }
        int defaultPort = https ? 443 : 80;
        int port = url.getPort() < 0 ? defaultPort : url.getPort();

        String hostHeader = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
        if (port != defaultPort) {
            hostHeader += ":" + port;
        }
        String path = url.getFile();
        if (path.length() == 0) {
            path = "/";
        } else if (path.charAt(0) == '?') {
            path = "/" + path;
        }

        Socket socket = open(host, port);
        TlsClientProtocol tls = null;
        try {
            socket.setSoTimeout(TIMEOUT_MS);
            InputStream rawIn;
            OutputStream out;
            if (https) {
                tls = TlsConnector.connect(socket, host, store);
                rawIn = tls.getInputStream();
                out = tls.getOutputStream();
            } else {
                rawIn = socket.getInputStream();
                out = socket.getOutputStream();
            }

            String req = "GET " + encode(path) + " HTTP/1.1\r\n"
                    + "Host: " + hostHeader + "\r\n"
                    + "User-Agent: LegacyRssReader/1.0 (Android 2.3)\r\n"
                    + "Accept: application/rss+xml, application/atom+xml, application/xml, */*\r\n"
                    + "Accept-Encoding: gzip\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(req.getBytes("US-ASCII"));
            out.flush();

            InputStream in = new BufferedInputStream(rawIn, 8192);
            do {
                String[] parts = readLine(in).split(" ", 3);
                if (parts.length < 2 || !parts[0].startsWith("HTTP/1.")) {
                    throw new IOException("不正なHTTP応答です");
                }
                try {
                    status[0] = Integer.parseInt(parts[1]);
                } catch (NumberFormatException e) {
                    throw new IOException("不正なステータスコードです");
                }
                headers.clear();
                String line;
                int count = 0;
                while ((line = readLine(in)).length() > 0) {
                    if (++count > MAX_HEADERS) {
                        throw new IOException("ヘッダが多すぎます");
                    }
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                                line.substring(colon + 1).trim());
                    }
                }
            } while (status[0] >= 100 && status[0] < 200);

            if (status[0] != 200) {
                return null;
            }
            String transfer = headers.get("transfer-encoding");
            if (transfer != null && transfer.toLowerCase(Locale.US).contains("chunked")) {
                return readChunked(in);
            }
            String length = headers.get("content-length");
            if (length != null) {
                try {
                    return readExactly(in, Integer.parseInt(length));
                } catch (NumberFormatException e) {
                    throw new IOException("Content-Length が不正です");
                }
            }
            return readAll(in);
        } finally {
            if (tls != null) {
                try {
                    tls.close();
                } catch (IOException ignored) {
                    // 本文は読み終えているので無視
                }
            }
            try {
                socket.close();
            } catch (IOException ignored) {
                // 無視
            }
        }
    }

    private static Socket open(String host, int port) throws IOException {
        IOException last = null;
        InetAddress[] addresses = InetAddress.getAllByName(host);
        for (int i = 0; i < addresses.length; i++) {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(addresses[i], port), TIMEOUT_MS);
                return socket;
            } catch (IOException e) {
                last = e;
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // 無視
                }
            }
        }
        throw last != null ? last : new IOException("接続できません: " + host);
    }

    /** 空白・制御文字・非ASCII だけを %XX にする (既存の %XX は保持)。 */
    static String encode(String path) throws IOException {
        byte[] bytes = path.getBytes("UTF-8");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xff;
            if (b <= 0x20 || b >= 0x7f) {
                sb.append(String.format(Locale.US, "%%%02X", b));
            } else {
                sb.append((char) b);
            }
        }
        return sb.toString();
    }

    private static String charsetOf(String contentType) {
        if (contentType == null) {
            return null;
        }
        String[] parts = contentType.split(";");
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].trim();
            if (p.toLowerCase(Locale.US).startsWith("charset=")) {
                return p.substring(8).replace("\"", "").trim();
            }
        }
        return null;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != '\n') {
            if (c < 0) {
                throw new EOFException("応答が途中で切れました");
            }
            if (sb.length() >= MAX_LINE) {
                throw new IOException("応答の行が長すぎます");
            }
            sb.append((char) c);
        }
        int n = sb.length();
        if (n > 0 && sb.charAt(n - 1) == '\r') {
            sb.setLength(n - 1);
        }
        return sb.toString();
    }

    private static byte[] readExactly(InputStream in, int length) throws IOException {
        if (length < 0 || length > MAX_BODY) {
            throw new IOException("フィードが大きすぎます");
        }
        byte[] data = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(data, off, length - off);
            if (n < 0) {
                throw new EOFException("本文が途中で切れました");
            }
            off += n;
        }
        return data;
    }

    private static byte[] readChunked(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            String line = readLine(in);
            int semi = line.indexOf(';');
            int size;
            try {
                size = Integer.parseInt((semi < 0 ? line : line.substring(0, semi)).trim(), 16);
            } catch (NumberFormatException e) {
                throw new IOException("chunk サイズが不正です");
            }
            if (size == 0) {
                return out.toByteArray();
            }
            if (size < 0 || size > MAX_BODY - out.size()) {
                throw new IOException("フィードが大きすぎます");
            }
            out.write(readExactly(in, size));
            readLine(in);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (out.size() + n > MAX_BODY) {
                throw new IOException("フィードが大きすぎます");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
