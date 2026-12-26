package com.ohgeonyoon.cremadashboard;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Android 4.2 (API 17) supports TLS 1.2 but leaves it disabled by default.
 * This factory wraps the platform SSLSocketFactory and enables TLS 1.2 / 1.1 / 1.0
 * plus every reasonably safe cipher suite the platform supports (including the
 * CBC-SHA suites that Cloudflare-fronted hosts such as Frankfurter and Google
 * Calendar still accept for legacy clients).
 */
public class Tls12SocketFactory extends SSLSocketFactory {

    private final SSLSocketFactory delegate;

    public Tls12SocketFactory(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return delegate.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket() throws IOException {
        return patch(delegate.createSocket());
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return patch(delegate.createSocket(s, host, port, autoClose));
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return patch(delegate.createSocket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return patch(delegate.createSocket(host, port, localHost, localPort));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return patch(delegate.createSocket(host, port));
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        return patch(delegate.createSocket(address, port, localAddress, localPort));
    }

    private Socket patch(Socket socket) {
        if (socket instanceof SSLSocket) {
            SSLSocket ssl = (SSLSocket) socket;
            try {
                String[] supportedProtocols = ssl.getSupportedProtocols();
                List<String> protocols = new ArrayList<String>();
                for (String p : supportedProtocols) {
                    if ("TLSv1.2".equals(p) || "TLSv1.1".equals(p) || "TLSv1".equals(p)) {
                        protocols.add(p);
                    }
                }
                if (!protocols.isEmpty()) {
                    ssl.setEnabledProtocols(protocols.toArray(new String[protocols.size()]));
                }

                String[] supportedCiphers = ssl.getSupportedCipherSuites();
                List<String> ciphers = new ArrayList<String>();
                for (String c : supportedCiphers) {
                    String u = c.toUpperCase(Locale.US);
                    if (u.contains("_NULL_") || u.contains("ANON") || u.contains("EXPORT")
                            || u.contains("RC4") || u.contains("MD5") || u.contains("3DES")
                            || u.contains("_DES_CBC") || u.contains("_EMPTY_")) {
                        continue;
                    }
                    ciphers.add(c);
                }
                if (!ciphers.isEmpty()) {
                    ssl.setEnabledCipherSuites(ciphers.toArray(new String[ciphers.size()]));
                }
            } catch (Throwable ignored) {
                // keep the platform defaults if anything goes wrong
            }
        }
        return socket;
    }
}
