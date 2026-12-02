package com.ghostnexora.vpn.tunnel.openvpn;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Builds the TLS context of an OpenVPN profile from inline PEM blocks: the CA
 * that authenticates the server and the optional client certificate and key.
 *
 * <p>OpenVPN does not match the server certificate against the host name; it
 * validates the chain against the profile CA and, when requested, the
 * extended key usage (remote-cert-tls server) and the subject name
 * (verify-x509-name).</p>
 */
final class OvpnCredentials {
    private static final char[] STORE_PASSWORD = "nexora".toCharArray();
    private static final String SERVER_AUTH = "1.3.6.1.5.5.7.3.1";

    private OvpnCredentials() {
    }

    static SSLContext context(OvpnConfig config) throws OvpnException {
        try {
            List<X509Certificate> authorities = new ArrayList<>();
            KeyManager[] keyManagers = null;
            if (config.ca != null) authorities.addAll(certificates(config.ca));
            if (config.pkcs12 != null) {
                KeyStore p12 = KeyStore.getInstance("PKCS12");
                p12.load(new ByteArrayInputStream(config.pkcs12), new char[0]);
                KeyStore store = emptyStore();
                for (Enumeration<String> aliases = p12.aliases(); aliases.hasMoreElements(); ) {
                    String alias = aliases.nextElement();
                    if (p12.isKeyEntry(alias)) {
                        Certificate[] chain = p12.getCertificateChain(alias);
                        store.setKeyEntry("client", p12.getKey(alias, new char[0]), STORE_PASSWORD, chain);
                        if (config.ca == null && chain != null) {
                            for (int i = 1; i < chain.length; i++) authorities.add((X509Certificate) chain[i]);
                        }
                    } else if (config.ca == null) {
                        authorities.add((X509Certificate) p12.getCertificate(alias));
                    }
                }
                keyManagers = keyManagers(store);
            } else if (config.cert != null && config.key != null) {
                List<X509Certificate> chain = certificates(config.cert);
                if (config.extraCerts != null) chain.addAll(certificates(config.extraCerts));
                if (chain.isEmpty()) throw new OvpnException("El bloque <cert> no contiene un certificado");
                PrivateKey privateKey = privateKey(config.key);
                KeyStore store = emptyStore();
                store.setKeyEntry("client", privateKey, STORE_PASSWORD, chain.toArray(new Certificate[0]));
                keyManagers = keyManagers(store);
            }
            if (authorities.isEmpty()) throw new OvpnException("El bloque <ca> no contiene certificados");

            KeyStore trust = emptyStore();
            for (int i = 0; i < authorities.size(); i++) trust.setCertificateEntry("ca" + i, authorities.get(i));
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(trust);
            X509TrustManager base = null;
            for (TrustManager manager : factory.getTrustManagers()) {
                if (manager instanceof X509TrustManager) base = (X509TrustManager) manager;
            }
            if (base == null) throw new OvpnException("No se pudo preparar la verificación del servidor");

            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keyManagers, new TrustManager[]{new ServerTrust(base, config)}, null);
            return context;
        } catch (OvpnException error) {
            throw error;
        } catch (Exception error) {
            throw new OvpnException("Certificados del perfil no válidos: " + message(error), error);
        }
    }

    private static KeyStore emptyStore() throws GeneralSecurityException, java.io.IOException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        return store;
    }

    private static KeyManager[] keyManagers(KeyStore store) throws GeneralSecurityException {
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(store, STORE_PASSWORD);
        return factory.getKeyManagers();
    }

    static List<X509Certificate> certificates(String pem) throws CertificateException, OvpnException {
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        List<X509Certificate> result = new ArrayList<>();
        for (byte[] der : pemBlocks(pem, "CERTIFICATE")) {
            result.add((X509Certificate) factory.generateCertificate(new ByteArrayInputStream(der)));
        }
        return result;
    }

    static PrivateKey privateKey(String pem) throws GeneralSecurityException, OvpnException {
        if (pem.contains("ENCRYPTED")) {
            throw new OvpnException("La clave privada está protegida con contraseña; todavía no es compatible");
        }
        List<byte[]> pkcs8 = pemBlocks(pem, "PRIVATE KEY");
        if (!pkcs8.isEmpty()) return fromPkcs8(pkcs8.get(0));
        List<byte[]> rsa = pemBlocks(pem, "RSA PRIVATE KEY");
        if (!rsa.isEmpty()) {
            // PKCS#8 { version 0, AlgorithmIdentifier { rsaEncryption, NULL }, OCTET STRING pkcs1 }
            byte[] algorithm = Der.sequence(Der.oid(new int[]{1, 2, 840, 113549, 1, 1, 1}), new byte[]{0x05, 0x00});
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(
                    Der.sequence(new byte[]{0x02, 0x01, 0x00}, algorithm, Der.octetString(rsa.get(0)))));
        }
        List<byte[]> ec = pemBlocks(pem, "EC PRIVATE KEY");
        if (!ec.isEmpty()) {
            byte[] curve = Der.ecCurveOid(ec.get(0));
            if (curve == null) throw new OvpnException("La clave EC no indica su curva");
            byte[] algorithm = Der.sequence(Der.oid(new int[]{1, 2, 840, 10045, 2, 1}), curve);
            return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(
                    Der.sequence(new byte[]{0x02, 0x01, 0x00}, algorithm, Der.octetString(ec.get(0)))));
        }
        throw new OvpnException("Formato de clave privada no reconocido");
    }

    private static PrivateKey fromPkcs8(byte[] der) throws GeneralSecurityException {
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(der);
        GeneralSecurityException last = null;
        for (String algorithm : new String[]{"RSA", "EC", "Ed25519"}) {
            try {
                return KeyFactory.getInstance(algorithm).generatePrivate(spec);
            } catch (GeneralSecurityException error) {
                last = error;
            }
        }
        throw last;
    }

    static List<byte[]> pemBlocks(String pem, String type) throws OvpnException {
        List<byte[]> result = new ArrayList<>();
        String begin = "-----BEGIN " + type + "-----";
        String end = "-----END " + type + "-----";
        int index = 0;
        while (true) {
            int start = pem.indexOf(begin, index);
            if (start < 0) break;
            int stop = pem.indexOf(end, start);
            if (stop < 0) throw new OvpnException("Bloque PEM incompleto (" + type + ")");
            String body = pem.substring(start + begin.length(), stop).replaceAll("\\s", "");
            try {
                result.add(Base64.getDecoder().decode(body));
            } catch (IllegalArgumentException error) {
                throw new OvpnException("Bloque PEM dañado (" + type + ")");
            }
            index = stop + end.length();
        }
        return result;
    }

    private static String message(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }

    /** Chain validation against the profile CA plus the optional OpenVPN identity checks. */
    static final class ServerTrust implements X509TrustManager {
        private final X509TrustManager base;
        private final OvpnConfig config;

        ServerTrust(X509TrustManager base, OvpnConfig config) {
            this.base = base;
            this.config = config;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Solo se verifica el servidor");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            base.checkServerTrusted(chain, authType);
            X509Certificate leaf = chain[0];
            if (config.remoteCertTlsServer) {
                List<String> usages = leaf.getExtendedKeyUsage();
                boolean nsServer = leaf.getExtensionValue("2.16.840.1.113730.1.1") != null;
                if ((usages == null || !usages.contains(SERVER_AUTH)) && !nsServer) {
                    throw new CertificateException("El certificado del servidor no es de tipo servidor (remote-cert-tls)");
                }
            }
            if (config.verifyX509Name != null) {
                String subject = leaf.getSubjectX500Principal().getName();
                String commonName = commonName(subject);
                String expected = config.verifyX509Name;
                boolean match;
                switch (config.verifyX509Type) {
                    case "name":
                        match = expected.equals(commonName);
                        break;
                    case "name-prefix":
                        match = commonName != null && commonName.startsWith(expected);
                        break;
                    default:
                        match = normalizeSubject(subject).equals(normalizeSubject(expected));
                }
                if (!match) throw new CertificateException("El nombre del servidor no coincide con verify-x509-name");
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return base.getAcceptedIssuers();
        }

        private static String commonName(String subject) {
            for (String part : subject.split(",")) {
                String trimmed = part.trim();
                if (trimmed.toUpperCase(Locale.US).startsWith("CN=")) return trimmed.substring(3);
            }
            return null;
        }

        private static String normalizeSubject(String subject) {
            String value = subject.trim();
            if (value.startsWith("/")) {
                // OpenSSL one-line form: /C=US/O=Org/CN=name
                List<String> parts = new ArrayList<>();
                for (String part : value.substring(1).split("/")) parts.add(0, part.trim());
                value = String.join(",", parts);
            }
            List<String> parts = new ArrayList<>();
            for (String part : value.split(",")) parts.add(part.trim().replace(" = ", "="));
            return String.join(",", parts).toUpperCase(Locale.US);
        }
    }

    /** Minimal DER encoder used to wrap PKCS#1 and SEC1 keys into PKCS#8. */
    static final class Der {
        private Der() {
        }

        static byte[] sequence(byte[]... parts) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (byte[] part : parts) body.write(part, 0, part.length);
            return tlv(0x30, body.toByteArray());
        }

        static byte[] octetString(byte[] value) {
            return tlv(0x04, value);
        }

        static byte[] oid(int[] arcs) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(arcs[0] * 40 + arcs[1]);
            for (int i = 2; i < arcs.length; i++) {
                int value = arcs[i];
                int count = 0;
                int[] digits = new int[5];
                do {
                    digits[count++] = value & 0x7F;
                    value >>>= 7;
                } while (value != 0);
                for (int j = count - 1; j >= 0; j--) body.write(digits[j] | (j > 0 ? 0x80 : 0));
            }
            return tlv(0x06, body.toByteArray());
        }

        static byte[] tlv(int tag, byte[] value) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(tag);
            int length = value.length;
            if (length < 0x80) {
                out.write(length);
            } else if (length < 0x100) {
                out.write(0x81);
                out.write(length);
            } else if (length < 0x10000) {
                out.write(0x82);
                out.write(length >> 8);
                out.write(length);
            } else {
                out.write(0x83);
                out.write(length >> 16);
                out.write(length >> 8);
                out.write(length);
            }
            out.write(value, 0, value.length);
            return out.toByteArray();
        }

        /** Extracts the named curve OID ([0] parameters) of a SEC1 ECPrivateKey. */
        static byte[] ecCurveOid(byte[] sec1) {
            int[] cursor = {0};
            if (sec1.length < 2 || sec1[0] != 0x30) return null;
            cursor[0] = 1;
            int sequenceLength = readLength(sec1, cursor);
            int end = Math.min(sec1.length, cursor[0] + sequenceLength);
            while (cursor[0] < end) {
                int tag = sec1[cursor[0]++] & 0xFF;
                int length = readLength(sec1, cursor);
                if (tag == 0xA0) {
                    int start = cursor[0];
                    if (sec1[start] != 0x06) return null;
                    return java.util.Arrays.copyOfRange(sec1, start, start + length);
                }
                cursor[0] += length;
            }
            return null;
        }

        private static int readLength(byte[] data, int[] cursor) {
            int first = data[cursor[0]++] & 0xFF;
            if (first < 0x80) return first;
            int count = first & 0x7F;
            int length = 0;
            for (int i = 0; i < count; i++) length = (length << 8) | (data[cursor[0]++] & 0xFF);
            return length;
        }
    }
}
