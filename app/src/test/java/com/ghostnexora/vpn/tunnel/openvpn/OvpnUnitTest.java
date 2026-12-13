package com.ghostnexora.vpn.tunnel.openvpn;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;

import org.junit.Test;

public class OvpnUnitTest {
    private static final String CA = "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----";

    private static String key() {
        StringBuilder hex = new StringBuilder("-----BEGIN OpenVPN Static key V1-----\n");
        for (int line = 0; line < 16; line++) {
            for (int i = 0; i < 16; i++) hex.append(String.format("%02x", (line * 16 + i) & 0xFF));
            hex.append('\n');
        }
        return hex.append("-----END OpenVPN Static key V1-----\n").toString();
    }

    @Test
    public void parsesAnInlineProfile() throws Exception {
        String text = "client\ndev tun\nproto tcp\nremote vpn.example.com 443\nremote 10.0.0.1 1194 udp\n"
                + "auth-user-pass\ncipher AES-256-CBC\ndata-ciphers AES-256-GCM:BF-CBC:CHACHA20-POLY1305\n"
                + "auth SHA256\nkey-direction 1\ncomp-lzo\nremote-cert-tls server\n"
                + "<ca>\n" + CA + "\n</ca>\n<tls-auth>\n" + key() + "</tls-auth>\n"
                + "<auth-user-pass>\nuser1\nsecret\n</auth-user-pass>\n";
        OvpnConfig config = OvpnConfig.parse(text);
        assertEquals(2, config.remotes.size());
        assertTrue(config.remotes.get(0).tcp);
        assertEquals(443, config.remotes.get(0).port);
        assertFalse(config.remotes.get(1).tcp);
        assertEquals(1, config.keyDirection);
        assertNotNull(config.tlsAuthKey);
        assertEquals("SHA256", config.authDigest);
        assertEquals(OvpnConfig.Compression.LZO, config.compression);
        assertEquals("user1", config.inlineUsername);
        assertEquals("AES-256-GCM", config.offeredCiphers().get(0));
        assertTrue("the legacy cipher of the profile is offered last",
                config.offeredCiphers().get(config.offeredCiphers().size() - 1).equals("AES-256-CBC"));
        assertTrue(OvpnConfig.looksLikeOvpn(text));
    }

    @Test
    public void rejectsUnsupportedOrIncompleteProfiles() {
        expectError("client\ndev tap\nremote a 1194\n<ca>\n" + CA + "\n</ca>\nauth-user-pass\n");
        expectError("client\nremote a 1194\nca ca.crt\nauth-user-pass\n");
        expectError("client\nremote a 1194\n<ca>\n" + CA + "\n</ca>\n");
        expectError("client\n<ca>\n" + CA + "\n</ca>\nauth-user-pass\n");
        expectError("client\nremote a 1194\n<ca>\n" + CA + "\n</ca>\nauth-user-pass\nsecret static.key\n");
    }

    private static void expectError(String text) {
        try {
            OvpnConfig.parse(text);
            fail("expected an error for:\n" + text);
        } catch (OvpnException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void tlsSniComesFromDirectiveOrVerifyX509Name() throws Exception {
        String base = "client\ndev tun\nproto tcp\nremote vpn.example.com 443\nauth-user-pass\n"
                + "<ca>\n" + CA + "\n</ca>\n";
        OvpnConfig explicit = OvpnConfig.parse(base + "tls-sni sni.example.net\n");
        assertEquals("sni.example.net", explicit.effectiveSniHost());
        assertEquals("sni.example.net", explicit.sniHost);
        OvpnConfig fromVerify = OvpnConfig.parse(base + "verify-x509-name vpn.example.com\n");
        assertEquals("vpn.example.com", fromVerify.effectiveSniHost());
        assertNull(fromVerify.sniHost);
        // A distinguished name is not a host name: no SNI is sent.
        OvpnConfig dn = OvpnConfig.parse(base + "verify-x509-name /C=US/O=Example\n");
        assertNull(dn.effectiveSniHost());
        OvpnConfig none = OvpnConfig.parse(base);
        assertNull(none.effectiveSniHost());
    }

    @Test
    public void tlsSniRejectsIpLiterals() {
        expectError("client\ndev tun\nproto tcp\nremote vpn.example.com 443\nauth-user-pass\n"
                + "<ca>\n" + CA + "\n</ca>\ntls-sni 10.0.0.1\n");
    }

    @Test
    public void clientHelloCarriesSni() throws Exception {
        javax.net.ssl.SSLContext context = javax.net.ssl.SSLContext.getInstance("TLS");
        context.init(null, null, null);
        OvpnTls tls = new OvpnTls(context, "sni.example.net", 443);
        tls.start();
        byte[] hello = tls.takeOutgoing();
        assertTrue("ClientHello expected", hello.length > 0);
        assertEquals("sni.example.net", sniInClientHello(hello));
    }

    @Test
    public void clientHelloWithoutSniHasNoSniExtension() throws Exception {
        javax.net.ssl.SSLContext context = javax.net.ssl.SSLContext.getInstance("TLS");
        context.init(null, null, null);
        OvpnTls tls = new OvpnTls(context);
        tls.start();
        byte[] hello = tls.takeOutgoing();
        assertTrue("ClientHello expected", hello.length > 0);
        assertNull(sniInClientHello(hello));
    }

    /** SNI host name of a TLS ClientHello record, or null when absent. */
    private static String sniInClientHello(byte[] record) {
        if (record.length < 9 || record[0] != 0x16 || record[5] != 0x01) return null;
        int pos = 9;
        pos += 2 + 32; // client version + random
        int sessionLen = record[pos++] & 0xFF;
        pos += sessionLen;
        int suitesLen = ((record[pos] & 0xFF) << 8) | (record[pos + 1] & 0xFF);
        pos += 2 + suitesLen;
        int compLen = record[pos++] & 0xFF;
        pos += compLen;
        int extLen = ((record[pos] & 0xFF) << 8) | (record[pos + 1] & 0xFF);
        pos += 2;
        int end = pos + extLen;
        while (pos + 4 <= end) {
            int type = ((record[pos] & 0xFF) << 8) | (record[pos + 1] & 0xFF);
            int len = ((record[pos + 2] & 0xFF) << 8) | (record[pos + 3] & 0xFF);
            pos += 4;
            if (type == 0) {
                int p = pos + 2; // server_name_list length
                if (record[p] == 0) {
                    int nameLen = ((record[p + 1] & 0xFF) << 8) | (record[p + 2] & 0xFF);
                    return new String(record, p + 3, nameLen, java.nio.charset.StandardCharsets.UTF_8);
                }
                return "";
            }
            pos += len;
        }
        return null;
    }

    @Test
    public void tlsAuthPacketsRoundTripBetweenOppositeDirections() throws Exception {
        byte[] staticKey = OvpnStaticKey.parse(key());
        OvpnControlWrapper client = new OvpnControlWrapper.TlsAuth(staticKey, 1, "SHA256");
        OvpnControlWrapper server = new OvpnControlWrapper.TlsAuth(staticKey, 0, "SHA256");
        byte[] sid = {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] body = {0, 0, 0, 0, 7, 42};
        byte[] wire = client.wrap((byte) 0x38, sid, body);
        assertArrayEquals(body, server.unwrap(wire, wire.length));
        assertNull("replayed packet must be rejected", server.unwrap(wire, wire.length));
        wire = client.wrap((byte) 0x38, sid, body);
        wire[wire.length - 1] ^= 1;
        assertNull("tampered packet must be rejected", server.unwrap(wire, wire.length));
    }

    @Test
    public void natRewritesAddressesAndKeepsChecksumsValid() throws Exception {
        OvpnNat nat = new OvpnNat("10.20.0.2", "10.8.0.6", "10.8.0.1", Arrays.asList("1.1.1.1", "8.8.8.8"), 1360);
        byte[] syn = tcpSyn(new byte[]{10, 20, 0, 2}, new byte[]{93, (byte) 184, (byte) 216, 34}, 1460);
        assertTrue(nat.outbound(syn, 0, syn.length));
        assertArrayEquals(new byte[]{10, 8, 0, 6}, Arrays.copyOfRange(syn, 12, 16));
        assertEquals(1360, OvpnNat.getShort(syn, 20 + 22));
        assertTrue(validIp(syn));
        assertTrue(validTransport(syn));

        byte[] dns = udp(new byte[]{10, 20, 0, 2}, new byte[]{1, 1, 1, 1}, 40000, 53);
        assertTrue(nat.outbound(dns, 0, dns.length));
        assertArrayEquals(new byte[]{10, 8, 0, 1}, Arrays.copyOfRange(dns, 16, 20));
        assertTrue(validIp(dns));
        assertTrue(validTransport(dns));

        byte[] answer = udp(new byte[]{10, 8, 0, 1}, new byte[]{10, 8, 0, 6}, 53, 40000);
        assertTrue(nat.inbound(answer, 0, answer.length));
        assertArrayEquals(new byte[]{1, 1, 1, 1}, Arrays.copyOfRange(answer, 12, 16));
        assertArrayEquals(new byte[]{10, 20, 0, 2}, Arrays.copyOfRange(answer, 16, 20));
        assertTrue(validIp(answer));
        assertTrue(validTransport(answer));

        byte[] ipv6 = new byte[40];
        ipv6[0] = 0x60;
        assertFalse(nat.outbound(ipv6, 0, ipv6.length));
    }

    @Test
    public void natTranslatesIpv6WhenTheServerPushesAnAddress() throws Exception {
        OvpnNat nat = new OvpnNat("10.20.0.2", "10.8.0.6", null, null, 1360, "fd00:20::2", "fd84::1000/64");
        assertTrue(nat.routesIpv6());
        byte[] echo = icmp6("fd00:20::2", "fd84::1", 128);
        assertEquals(0, OpenVpnInteropTest.icmp6Checksum(echo));
        assertTrue(nat.outbound(echo, 0, echo.length));
        assertArrayEquals(java.net.InetAddress.getByName("fd84::1000").getAddress(), Arrays.copyOfRange(echo, 8, 24));
        assertEquals(0, OpenVpnInteropTest.icmp6Checksum(echo));

        byte[] reply = icmp6("fd84::1", "fd84::1000", 129);
        assertTrue(nat.inbound(reply, 0, reply.length));
        assertArrayEquals(java.net.InetAddress.getByName("fd00:20::2").getAddress(), Arrays.copyOfRange(reply, 24, 40));
        assertEquals(0, OpenVpnInteropTest.icmp6Checksum(reply));

        OvpnNat ipv4Only = new OvpnNat("10.20.0.2", "10.8.0.6", null, null, 1360);
        assertFalse(ipv4Only.outbound(icmp6("fd00:20::2", "fd84::1", 128), 0, 56));
    }

    private static byte[] icmp6(String source, String destination, int type) throws Exception {
        byte[] p = new byte[40 + 16];
        p[0] = 0x60;
        p[5] = 16;
        p[6] = 58;
        p[7] = 64;
        System.arraycopy(java.net.InetAddress.getByName(source).getAddress(), 0, p, 8, 16);
        System.arraycopy(java.net.InetAddress.getByName(destination).getAddress(), 0, p, 24, 16);
        p[40] = (byte) type;
        for (int i = 44; i < p.length; i++) p[i] = (byte) i;
        OvpnNat.putShort(p, 42, OpenVpnInteropTest.icmp6Checksum(p));
        return p;
    }

    private static byte[] tcpSyn(byte[] source, byte[] destination, int mss) {
        byte[] p = new byte[20 + 24];
        p[0] = 0x45;
        OvpnNat.putShort(p, 2, p.length);
        p[8] = 64;
        p[9] = 6;
        System.arraycopy(source, 0, p, 12, 4);
        System.arraycopy(destination, 0, p, 16, 4);
        OvpnNat.putShort(p, 20, 51000);
        OvpnNat.putShort(p, 22, 443);
        p[20 + 12] = 0x60;
        p[20 + 13] = 0x02;
        OvpnNat.putShort(p, 20 + 14, 65535);
        p[20 + 20] = 2;
        p[20 + 21] = 4;
        OvpnNat.putShort(p, 20 + 22, mss);
        finish(p);
        return p;
    }

    private static byte[] udp(byte[] source, byte[] destination, int sourcePort, int destinationPort) {
        byte[] p = new byte[20 + 8 + 12];
        p[0] = 0x45;
        OvpnNat.putShort(p, 2, p.length);
        p[8] = 64;
        p[9] = 17;
        System.arraycopy(source, 0, p, 12, 4);
        System.arraycopy(destination, 0, p, 16, 4);
        OvpnNat.putShort(p, 20, sourcePort);
        OvpnNat.putShort(p, 22, destinationPort);
        OvpnNat.putShort(p, 24, 8 + 12);
        for (int i = 28; i < p.length; i++) p[i] = (byte) i;
        finish(p);
        return p;
    }

    private static void finish(byte[] p) {
        OvpnNat.putShort(p, 10, OpenVpnInteropTest.checksum(p, 0, 20));
        int offset = p[9] == 6 ? 36 : 26;
        OvpnNat.putShort(p, offset, transportSum(p));
    }

    private static int transportSum(byte[] p) {
        int length = p.length - 20;
        byte[] pseudo = new byte[12 + length];
        System.arraycopy(p, 12, pseudo, 0, 8);
        pseudo[9] = p[9];
        OvpnNat.putShort(pseudo, 10, length);
        System.arraycopy(p, 20, pseudo, 12, length);
        int offset = 12 + (p[9] == 6 ? 16 : 6);
        pseudo[offset] = 0;
        pseudo[offset + 1] = 0;
        return OpenVpnInteropTest.checksum(pseudo, 0, pseudo.length);
    }

    private static boolean validIp(byte[] p) {
        return OpenVpnInteropTest.checksum(p, 0, 20) == 0;
    }

    private static boolean validTransport(byte[] p) {
        int offset = p[9] == 6 ? 36 : 26;
        return OvpnNat.getShort(p, offset) == transportSum(p);
    }
}
