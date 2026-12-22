package com.example.rssreader;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.security.GeneralSecurityException;
import java.security.cert.CertPathBuilder;
import java.security.cert.CertStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.CollectionCertStoreParameters;
import java.security.cert.PKIXBuilderParameters;
import java.security.cert.X509CertSelector;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 証明書チェーン (署名・期限・CA制約) とホスト名の検証。 */
public final class CertVerifier {
    private static final String SERVER_AUTH = "1.3.6.1.5.5.7.3.1";
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");

    public static boolean isIpAddress(String host) {
        return host.indexOf(':') >= 0 || IPV4.matcher(host).matches();
    }

    public static void verify(byte[][] chainDer, String host, TrustStore store)
            throws CertificateException {
        if (chainDer.length == 0) {
            throw new CertificateException("サーバー証明書がありません");
        }
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509", store.provider);
            List<X509Certificate> chain = new ArrayList<X509Certificate>();
            for (int i = 0; i < chainDer.length; i++) {
                chain.add((X509Certificate) factory.generateCertificate(
                        new ByteArrayInputStream(chainDer[i])));
            }
            X509Certificate leaf = chain.get(0);

            List<String> usages = leaf.getExtendedKeyUsage();
            if (usages != null && !usages.contains(SERVER_AUTH)) {
                throw new CertificateException("サーバー認証用の証明書ではありません");
            }
            checkHost(leaf, host);

            X509CertSelector selector = new X509CertSelector();
            selector.setCertificate(leaf);
            PKIXBuilderParameters params = new PKIXBuilderParameters(store.anchors, selector);
            params.setRevocationEnabled(false); // 失効確認は行わない
            params.addCertStore(CertStore.getInstance("Collection",
                    new CollectionCertStoreParameters(chain), store.provider));
            CertPathBuilder.getInstance("PKIX", store.provider).build(params);
        } catch (CertificateException e) {
            throw e;
        } catch (GeneralSecurityException e) {
            throw new CertificateException("証明書を検証できません (端末の日時も確認): "
                    + e.getMessage(), e);
        }
    }

    /** SAN のみで照合する (CN は使わない)。 */
    private static void checkHost(X509Certificate cert, String host) throws CertificateException {
        boolean ip = isIpAddress(host);
        Collection<List<?>> names = cert.getSubjectAlternativeNames();
        if (names != null) {
            for (List<?> entry : names) {
                int type = ((Integer) entry.get(0)).intValue();
                if (ip && type == 7 && sameAddress(host, (String) entry.get(1))) {
                    return;
                }
                if (!ip && type == 2 && matchesDns(host, (String) entry.get(1))) {
                    return;
                }
            }
        }
        throw new CertificateException("証明書のホスト名が一致しません: " + host);
    }

    private static boolean sameAddress(String a, String b) {
        try {
            // どちらも IP リテラルなので DNS 問い合わせは起きない
            return isIpAddress(b) && Arrays.equals(
                    InetAddress.getByName(a).getAddress(), InetAddress.getByName(b).getAddress());
        } catch (UnknownHostException e) {
            return false;
        }
    }

    static boolean matchesDns(String host, String pattern) {
        String h = host.toLowerCase(Locale.US);
        String p = pattern.toLowerCase(Locale.US);
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        if (!p.startsWith("*.")) {
            return h.equals(p);
        }
        String suffix = p.substring(1); // ".example.com"
        int dot = h.indexOf('.');
        // ワイルドカードは左端の1ラベルのみ。"*.com" は拒否
        return suffix.indexOf('.', 1) > 0 && dot > 0 && h.substring(dot).equals(suffix);
    }
}
