package com.ohgeonyoon.cremadashboard;

import android.content.Context;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Tiny HTTPS helper for Android 4.2:
 *  - TLS 1.2 enabled through {@link Tls12SocketFactory}
 *  - Trust store = Android system roots OR the modern roots bundled in res/raw/roots.pem
 *    (Android 4.2's system store predates Let's Encrypt / Google Trust Services)
 *  - Wildcard-tolerant hostname verifier (Android 4.2's default verifier has quirks)
 *  - Optional plain-HTTP fallback for the public Open-Meteo endpoints, because
 *    Cloudflare only offers ECDSA-GCM suites there which API 17 cannot negotiate.
 */
public final class Net {

    private static SSLSocketFactory sFactory;
    private static HostnameVerifier sVerifier;

    private Net() {
    }

    public static final class HttpResult {
        public String body;
        public boolean insecureHttp;
        public String url;
    }

    public static synchronized void init(Context context) {
        if (sFactory != null) {
            return;
        }
        X509TrustManager system = null;
        try {
            system = trustManagerFor(null);
        } catch (Throwable ignored) {
        }

        X509TrustManager bundled = null;
        try {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            List<X509Certificate> certs = loadPemCerts(context, R.raw.roots);
            int i = 0;
            for (X509Certificate cert : certs) {
                ks.setCertificateEntry("root" + (i++), cert);
            }
            bundled = trustManagerFor(ks);
        } catch (Throwable ignored) {
        }

        try {
            TrustManager[] tms;
            if (system != null && bundled != null) {
                tms = new TrustManager[]{new CombinedTrustManager(system, bundled)};
            } else if (system != null) {
                tms = new TrustManager[]{system};
            } else if (bundled != null) {
                tms = new TrustManager[]{bundled};
            } else {
                tms = null;
            }
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, tms, null);
            sFactory = new Tls12SocketFactory(sc.getSocketFactory());
        } catch (Throwable t) {
            sFactory = null;
        }
        sVerifier = new CompatHostnameVerifier();
    }

    private static X509TrustManager trustManagerFor(KeyStore ks) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager) {
                return (X509TrustManager) tm;
            }
        }
        return null;
    }

    private static List<X509Certificate> loadPemCerts(Context context, int rawId) throws Exception {
        List<X509Certificate> out = new ArrayList<X509Certificate>();
        InputStream in = context.getResources().openRawResource(rawId);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
        String pem = new String(bos.toByteArray(), "UTF-8");
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        String begin = "-----BEGIN CERTIFICATE-----";
        String end = "-----END CERTIFICATE-----";
        int pos = 0;
        while (true) {
            int s = pem.indexOf(begin, pos);
            if (s < 0) {
                break;
            }
            int e = pem.indexOf(end, s);
            if (e < 0) {
                break;
            }
            String block = pem.substring(s, e + end.length());
            byte[] bytes = block.getBytes("US-ASCII");
            Certificate c = cf.generateCertificate(new ByteArrayInputStream(bytes));
            if (c instanceof X509Certificate) {
                out.add((X509Certificate) c);
            }
            pos = e + end.length();
        }
        return out;
    }

    public static HttpResult get(String httpsUrl, boolean allowHttpFallback) throws IOException {
        return get(httpsUrl, allowHttpFallback, defaultUserAgent(), null);
    }

    /** Same as {@link #get(String, boolean)} with a custom User-Agent (some public quote APIs need a browser UA). */
    public static HttpResult get(String httpsUrl, boolean allowHttpFallback, String userAgent) throws IOException {
        return get(httpsUrl, allowHttpFallback, userAgent, null);
    }

    public static HttpResult get(String httpsUrl, boolean allowHttpFallback, String userAgent, String referer) throws IOException {
        IOException first;
        try {
            return getOnce(httpsUrl, false, userAgent, referer);
        } catch (IOException e) {
            first = e;
        }
        if (allowHttpFallback && httpsUrl.startsWith("https://")) {
            String httpUrl = "http://" + httpsUrl.substring("https://".length());
            try {
                return getOnce(httpUrl, true, userAgent, referer);
            } catch (IOException e) {
                throw new IOException(first.getMessage() + " / HTTP 대체 실패: " + e.getMessage());
            }
        }
        throw first;
    }

    private static String defaultUserAgent() {
        return "CremaDashboard/2.1 (Android " + android.os.Build.VERSION.RELEASE + ")";
    }

    private static HttpResult getOnce(String urlStr, boolean insecure, String userAgent, String referer) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            // Power saving: short timeouts so one failed endpoint never stalls the refresh burst.
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", userAgent == null ? defaultUserAgent() : userAgent);
            conn.setRequestProperty("Accept", "*/*");
            if (referer != null) {
                conn.setRequestProperty("Referer", referer);
            }
            if (conn instanceof HttpsURLConnection) {
                HttpsURLConnection https = (HttpsURLConnection) conn;
                if (sFactory != null) {
                    https.setSSLSocketFactory(sFactory);
                }
                if (sVerifier != null) {
                    https.setHostnameVerifier(sVerifier);
                }
            }
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            InputStream in = conn.getInputStream();
            String body;
            try {
                body = readAll(in);
            } finally {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
            HttpResult r = new HttpResult();
            r.body = body;
            r.insecureHttp = insecure;
            r.url = urlStr;
            return r;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    /**
     * True when the exception (or any of its causes) says the host/network is unreachable —
     * e.g. UnknownHostException "Unable to resolve host" when Wi-Fi is off or DNS fails.
     */
    public static boolean isOffline(Throwable t) {
        Throwable c = t;
        for (int i = 0; c != null && i < 8; i++) {
            String name = c.getClass().getSimpleName();
            if (name.contains("UnknownHost")) {
                return true;
            }
            String msg = c.getMessage();
            if (msg != null) {
                String m = msg.toLowerCase(Locale.US);
                if (m.contains("unable to resolve host")
                        || m.contains("no address associated with hostname")
                        || m.contains("network is unreachable")
                        || m.contains("unknownhost")) {
                    return true;
                }
            }
            c = c.getCause();
        }
        return false;
    }

    /** Translates a network exception into a short Korean label. */
    public static String shortError(Throwable t) {
        if (t == null) {
            return "오류";
        }
        if (isOffline(t)) {
            return "오프라인";
        }
        String name = t.getClass().getSimpleName();
        if (name.contains("SSL") || name.contains("Certificate") || name.contains("CertPath")) {
            return "TLS 오류";
        }
        if (name.contains("Timeout")) {
            return "시간초과";
        }
        if (name.contains("Connect")) {
            return "연결 실패";
        }
        String msg = t.getMessage();
        if (msg != null && msg.length() > 0) {
            return msg.length() > 40 ? msg.substring(0, 40) : msg;
        }
        return name;
    }

    static final class CombinedTrustManager implements X509TrustManager {

        private final X509TrustManager system;
        private final X509TrustManager bundled;

        CombinedTrustManager(X509TrustManager system, X509TrustManager bundled) {
            this.system = system;
            this.bundled = bundled;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Client certificates are not used");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            CertificateException first = null;
            if (system != null) {
                try {
                    system.checkServerTrusted(chain, authType);
                    return;
                } catch (CertificateException e) {
                    first = e;
                } catch (RuntimeException e) {
                    first = new CertificateException(e);
                }
            }
            if (bundled != null) {
                try {
                    bundled.checkServerTrusted(chain, authType);
                    return;
                } catch (CertificateException e) {
                    if (first == null) {
                        first = e;
                    }
                } catch (RuntimeException e) {
                    if (first == null) {
                        first = new CertificateException(e);
                    }
                }
            }
            if (first != null) {
                throw first;
            }
            throw new CertificateException("No trust manager available");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> all = new ArrayList<X509Certificate>();
            if (system != null) {
                X509Certificate[] a = system.getAcceptedIssuers();
                if (a != null) {
                    for (X509Certificate c : a) {
                        all.add(c);
                    }
                }
            }
            if (bundled != null) {
                X509Certificate[] b = bundled.getAcceptedIssuers();
                if (b != null) {
                    for (X509Certificate c : b) {
                        all.add(c);
                    }
                }
            }
            return all.toArray(new X509Certificate[all.size()]);
        }
    }

    static final class CompatHostnameVerifier implements HostnameVerifier {

        @Override
        public boolean verify(String host, SSLSession session) {
            if (host == null || session == null) {
                return false;
            }
            try {
                HostnameVerifier def = HttpsURLConnection.getDefaultHostnameVerifier();
                if (def != null && def.verify(host, session)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
            try {
                Certificate[] certs = session.getPeerCertificates();
                if (certs == null || certs.length == 0 || !(certs[0] instanceof X509Certificate)) {
                    return false;
                }
                X509Certificate cert = (X509Certificate) certs[0];
                boolean hasDns = false;
                Collection<List<?>> sans = null;
                try {
                    sans = cert.getSubjectAlternativeNames();
                } catch (Throwable ignored) {
                }
                if (sans != null) {
                    for (List<?> entry : sans) {
                        if (entry == null || entry.size() < 2) {
                            continue;
                        }
                        Object type = entry.get(0);
                        Object val = entry.get(1);
                        if (!(type instanceof Integer) || !(val instanceof String)) {
                            continue;
                        }
                        if (((Integer) type).intValue() != 2) {
                            continue;
                        }
                        hasDns = true;
                        if (matchDns(host, (String) val)) {
                            return true;
                        }
                    }
                }
                if (!hasDns) {
                    String dn = cert.getSubjectDN() != null ? cert.getSubjectDN().getName() : "";
                    int idx = dn.indexOf("CN=");
                    if (idx >= 0) {
                        String cn = dn.substring(idx + 3);
                        int comma = cn.indexOf(',');
                        if (comma >= 0) {
                            cn = cn.substring(0, comma);
                        }
                        if (matchDns(host, cn.trim())) {
                            return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            return false;
        }

        static boolean matchDns(String host, String pattern) {
            if (host == null || pattern == null) {
                return false;
            }
            String h = host.toLowerCase(Locale.US);
            String p = pattern.toLowerCase(Locale.US);
            if (p.startsWith("*.")) {
                String rest = p.substring(2);
                int dot = h.indexOf('.');
                return dot > 0 && h.substring(dot + 1).equals(rest);
            }
            return h.equals(p);
        }
    }
}
