package com.example.rssreader;

import java.io.IOException;
import java.net.Socket;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.util.Vector;

import legacy.bc.tls.AlertDescription;
import legacy.bc.tls.CertificateRequest;
import legacy.bc.tls.DefaultTlsClient;
import legacy.bc.tls.NameType;
import legacy.bc.tls.ProtocolVersion;
import legacy.bc.tls.ServerName;
import legacy.bc.tls.TlsAuthentication;
import legacy.bc.tls.TlsClientProtocol;
import legacy.bc.tls.TlsCredentials;
import legacy.bc.tls.TlsFatalAlert;
import legacy.bc.tls.TlsServerCertificate;
import legacy.bc.tls.crypto.TlsCertificate;
import legacy.bc.tls.crypto.impl.bc.BcTlsCrypto;

/** 接続済み TCP ソケット上で TLS 1.2 / 1.3 を開始する。 */
final class TlsConnector {
    private static final SecureRandom RANDOM = new SecureRandom();

    static TlsClientProtocol connect(Socket socket, final String host, final TrustStore store)
            throws IOException {
        TlsClientProtocol protocol = new TlsClientProtocol(
                socket.getInputStream(), socket.getOutputStream());

        protocol.connect(new DefaultTlsClient(new BcTlsCrypto(RANDOM)) {
            @Override
            protected ProtocolVersion[] getSupportedVersions() {
                return ProtocolVersion.TLSv13.downTo(ProtocolVersion.TLSv12);
            }

            @Override
            protected Vector getSNIServerNames() {
                if (CertVerifier.isIpAddress(host)) {
                    return null; // IP アドレスには SNI を付けない
                }
                try {
                    Vector<ServerName> names = new Vector<ServerName>();
                    names.addElement(new ServerName(NameType.host_name, host.getBytes("US-ASCII")));
                    return names;
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            public TlsAuthentication getAuthentication() throws IOException {
                return new TlsAuthentication() {
                    @Override
                    public void notifyServerCertificate(TlsServerCertificate server)
                            throws IOException {
                        TlsCertificate[] certs = server.getCertificate().getCertificateList();
                        byte[][] der = new byte[certs.length][];
                        for (int i = 0; i < certs.length; i++) {
                            der[i] = certs[i].getEncoded();
                        }
                        try {
                            CertVerifier.verify(der, host, store);
                        } catch (CertificateException e) {
                            // 例外を投げることでハンドシェイクを中断する
                            throw new TlsFatalAlert(AlertDescription.bad_certificate, e);
                        }
                    }

                    @Override
                    public TlsCredentials getClientCredentials(CertificateRequest request) {
                        return null;
                    }
                };
            }
        });
        return protocol;
    }
}
