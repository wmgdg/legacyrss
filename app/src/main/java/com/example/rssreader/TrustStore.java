package com.example.rssreader;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.security.cert.CertificateFactory;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.Set;

import legacy.bc.jce.provider.BouncyCastleProvider;
import legacy.bc.util.encoders.Base64;

/** cacert.pem から作る自前のトラストストア。OS の証明書は一切使わない。 */
public final class TrustStore {
    public final Provider provider;
    public final Set<TrustAnchor> anchors;

    private TrustStore(Provider provider, Set<TrustAnchor> anchors) {
        this.provider = provider;
        this.anchors = anchors;
    }

    public static TrustStore load(InputStream pem) throws IOException, GeneralSecurityException {
        // OS 内蔵の "BC" と衝突しないよう Security.addProvider はせず、インスタンスを直接使う
        Provider provider = new BouncyCastleProvider();
        CertificateFactory factory = CertificateFactory.getInstance("X.509", provider);
        Set<TrustAnchor> anchors = new HashSet<TrustAnchor>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(pem, "US-ASCII"));
        try {
            StringBuilder block = null;
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.equals("-----BEGIN CERTIFICATE-----")) {
                    block = new StringBuilder();
                } else if (line.equals("-----END CERTIFICATE-----")) {
                    if (block != null) {
                        try {
                            byte[] der = Base64.decode(block.toString());
                            X509Certificate cert = (X509Certificate) factory.generateCertificate(
                                    new ByteArrayInputStream(der));
                            anchors.add(new TrustAnchor(cert, null));
                        } catch (Exception e) {
                            // 読めない証明書は信頼しないだけなのでスキップ
                        }
                        block = null;
                    }
                } else if (block != null) {
                    block.append(line);
                }
            }
        } finally {
            reader.close();
        }
        if (anchors.isEmpty()) {
            throw new GeneralSecurityException("cacert.pem に証明書がありません");
        }
        return new TrustStore(provider, anchors);
    }
}
