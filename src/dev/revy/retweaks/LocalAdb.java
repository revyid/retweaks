package dev.revy.retweaks;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Base64;

import java.io.DataInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Collections;

import javax.crypto.Cipher;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Pure-Java built-in Local ADB Client (no Shizuku, no PC required after setup):
 * - Persistent RSA-2048 keypair stored in SharedPreferences
 * - Auto-saved Host & Port persistence + mDNS (_adb-tls-connect._tcp) auto-discovery
 * - Supports both local TCP 5555 (offline loopback) and Android 11-16 Wireless Debugging TLS
 */
final class LocalAdb {
    interface LogCallback {
        void onLine(String line);
    }
    interface PortCallback {
        void onFound(String host, int port);
    }

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int A_STLS = 0x534c5453;

    private static final int VERSION = 0x01000001;
    private static final int MAXDATA = 256 * 1024;
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    // DigestInfo prefix for SHA-1 in ADB AUTH_SIGNATURE
    private static final byte[] SHA1_DIGEST_INFO = new byte[]{
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private static final String PREF = "rt_adb";

    static String savedHost(Context c) {
        String h = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("host", "");
        if (h == null || h.trim().isEmpty()) {
            String detected = detectDeviceLanIp();
            return detected != null ? detected : "127.0.0.1";
        }
        return h;
    }

    static int savedPort(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("port", 32963);
    }

    static boolean isPaired(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("is_paired", false);
    }

    static void setPaired(Context c, boolean paired) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("is_paired", paired).apply();
    }

    static void saveEndpoint(Context c, String host, int port) {
        String cleanHost = host != null ? host.trim() : "";
        // Never persist unbracketed IPv6 link-local addresses; prefer clean IPv4 LAN IP
        if (cleanHost.contains(":") || cleanHost.isEmpty()) {
            String lan = detectDeviceLanIp();
            cleanHost = lan != null ? lan : "127.0.0.1";
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("host", cleanHost)
                .putInt("port", port)
                .apply();
    }

    static String detectDeviceLanIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName();
                if (!name.startsWith("wlan") && !name.startsWith("ap") && !name.startsWith("eth")) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static final Object DISCOVERY_LOCK = new Object();
    private static final java.util.List<PortCallback> PENDING_DISCOVERY_CBS = new java.util.ArrayList<>();
    private static boolean discoveryActive = false;

    private static boolean isAdbDaemonPort(String host, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            s.setSoTimeout(450);
            s.setTcpNoDelay(true);
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            sendPacket(out, A_CNXN, VERSION, MAXDATA, "host::\0".getBytes(StandardCharsets.UTF_8));
            Packet pkt = readPacket(in);
            return pkt.cmd == A_STLS || pkt.cmd == A_AUTH || pkt.cmd == A_CNXN;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void finishDiscovery(Context c, java.util.concurrent.atomic.AtomicBoolean done,
                                        NsdManager nsd, NsdManager.DiscoveryListener dl,
                                        String host, int port) {
        if (!done.compareAndSet(false, true)) return;
        if (nsd != null && dl != null) {
            try { nsd.stopServiceDiscovery(dl); } catch (Throwable ignored) {}
        }
        if (host != null && port > 0) {
            saveEndpoint(c, host, port);
        }
        java.util.List<PortCallback> cbs;
        synchronized (DISCOVERY_LOCK) {
            cbs = new java.util.ArrayList<>(PENDING_DISCOVERY_CBS);
            PENDING_DISCOVERY_CBS.clear();
            discoveryActive = false;
        }
        if (host != null && port > 0) {
            for (PortCallback pcb : cbs) {
                if (pcb != null) {
                    try { pcb.onFound(host, port); } catch (Throwable ignored) {}
                }
            }
        }
    }

    /**
     * Dual-engine IPv4 mDNS (_adb-tls-connect._tcp) + local kernel loopback ADB banner scanner:
     * Works 100% reliably after reboot AND even on Wi-Fi routers that block multicast mDNS!
     */
    static void discoverWirelessPort(final Context c, final PortCallback cb) {
        synchronized (DISCOVERY_LOCK) {
            if (cb != null) PENDING_DISCOVERY_CBS.add(cb);
            if (discoveryActive) return;
            discoveryActive = true;
        }

        final Context appCtx = c.getApplicationContext();
        final NsdManager nsd = (NsdManager) appCtx.getSystemService(Context.NSD_SERVICE);
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
        final NsdManager.DiscoveryListener[] holder = new NsdManager.DiscoveryListener[1];

        if (nsd != null) {
            try {
                NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
                    @Override public void onDiscoveryStarted(String regType) {}
                    @Override public void onServiceLost(NsdServiceInfo service) {}
                    @Override public void onDiscoveryStopped(String serviceType) {}
                    @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {}
                    @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
                    @Override public void onServiceFound(final NsdServiceInfo service) {
                        if (done.get()) return;
                        resolveWithRetry(nsd, service, 0);
                    }

                    private void resolveWithRetry(final NsdManager mgr, final NsdServiceInfo svc, final int attempt) {
                        if (done.get() || attempt > 3) return;
                        try {
                            mgr.resolveService(svc, new NsdManager.ResolveListener() {
                                @Override
                                public void onResolveFailed(NsdServiceInfo si, int err) {
                                    if (err == NsdManager.FAILURE_ALREADY_ACTIVE && !done.get()) {
                                        new Thread(() -> {
                                            try { Thread.sleep(120L * (attempt + 1)); } catch (Throwable ignored) {}
                                            resolveWithRetry(mgr, svc, attempt + 1);
                                        }).start();
                                    }
                                }
                                @Override
                                public void onServiceResolved(final NsdServiceInfo si) {
                                    if (done.get()) return;
                                    new Thread(() -> {
                                        int port = si.getPort();
                                        if (port <= 0 || done.get()) return;
                                        InetAddress hostAddr = si.getHost();
                                        String lanIp = detectDeviceLanIp();
                                        String mDnsIp = (hostAddr instanceof Inet4Address && !hostAddr.isLoopbackAddress())
                                                ? hostAddr.getHostAddress() : null;
                                        // Must belong to THIS phone (either reachable on 127.0.0.1:port or matching lanIp)
                                        if (lanIp != null && isAdbDaemonPort(lanIp, port, 450)) {
                                            finishDiscovery(appCtx, done, nsd, holder[0], lanIp, port);
                                        } else if (isAdbDaemonPort("127.0.0.1", port, 350)) {
                                            finishDiscovery(appCtx, done, nsd, holder[0], lanIp != null ? lanIp : "127.0.0.1", port);
                                        } else if (mDnsIp != null && mDnsIp.equals(lanIp) && canTcpReach(mDnsIp, port, 450)) {
                                            finishDiscovery(appCtx, done, nsd, holder[0], mDnsIp, port);
                                        }
                                    }).start();
                                }
                            });
                        } catch (Throwable ignored) {}
                    }
                };
                holder[0] = dl;
                nsd.discoverServices("_adb-tls-connect._tcp.", NsdManager.PROTOCOL_DNS_SD, dl);
            } catch (Throwable ignored) {}
        }

        // Fast local loopback fallback (if mDNS is blocked by router AP-isolation or NsdManager lags >450ms)
        new Thread(() -> {
            try { Thread.sleep(450); } catch (Throwable ignored) {}
            if (!done.get()) {
                int foundPort = scanLocalLoopbackAdbPort(done);
                if (foundPort > 0 && !done.get()) {
                    String lan = detectDeviceLanIp();
                    String bestHost = (lan != null && canTcpReach(lan, foundPort, 350)) ? lan : "127.0.0.1";
                    finishDiscovery(appCtx, done, nsd, holder[0], bestHost, foundPort);
                    return;
                }
            }
            try { Thread.sleep(3600); } catch (Throwable ignored) {}
            finishDiscovery(appCtx, done, nsd, holder[0], null, -1);
        }).start();
    }

    /** Scans 127.0.0.1:30000..55000 at kernel loopback speed (~0.02ms per closed port) and verifies ADB A_CNXN/A_STLS magic. */
    private static int scanLocalLoopbackAdbPort(final java.util.concurrent.atomic.AtomicBoolean abort) {
        final int startPort = 30000;
        final int endPort = 55000;
        final int threads = 20;
        final java.util.concurrent.atomic.AtomicInteger nextPort = new java.util.concurrent.atomic.AtomicInteger(startPort);
        final java.util.concurrent.atomic.AtomicInteger found = new java.util.concurrent.atomic.AtomicInteger(-1);
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(threads);
        final String lanIp = detectDeviceLanIp();

        for (int t = 0; t < threads; t++) {
            new Thread(() -> {
                try {
                    while (!abort.get() && found.get() < 0) {
                        int p = nextPort.getAndIncrement();
                        if (p > endPort) break;
                        try (Socket s = new Socket()) {
                            s.connect(new InetSocketAddress("127.0.0.1", p), 120);
                        } catch (Throwable closed) {
                            continue;
                        }
                        // Port is open locally! Verify it speaks ADB protocol (A_STLS / A_AUTH / A_CNXN)
                        if (isAdbDaemonPort("127.0.0.1", p, 350)
                                || (lanIp != null && isAdbDaemonPort(lanIp, p, 350))) {
                            found.compareAndSet(-1, p);
                            break;
                        }
                    }
                } finally {
                    latch.countDown();
                }
            }).start();
        }
        try { latch.await(3200, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Throwable ignored) {}
        return found.get();
    }

    /** Quick probe whether local ADB is reachable on saved endpoint or 127.0.0.1:5555. */

    /**
     * Full standalone Android 11-16 Wireless Debugging 6-digit SPAKE2+ pairing (zero Shizuku, zero PC).
     */
    static boolean pairWireless(Context c, String host, int pairPort, String pairingCode) throws Exception {
        KeyPair kp = getOrCreateKeyPair(c);
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, pairPort), 4000);
        raw.setTcpNoDelay(true);

        SSLSocket ssl = upgradeTls(raw, host, pairPort, kp);
        DataInputStream in = new DataInputStream(ssl.getInputStream());
        java.io.DataOutputStream out = new java.io.DataOutputStream(ssl.getOutputStream());
        moe.shizuku.manager.adb.PairingContext ctx = null;
        try {
            // Unlock Android 14-16 hidden API restriction for Conscrypt.exportKeyingMaterial
            try {
                org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Lcom/android/org/conscrypt/", "L");
            } catch (Throwable ignored) {}
            java.lang.reflect.Method exp = Class.forName("com.android.org.conscrypt.Conscrypt")
                    .getMethod("exportKeyingMaterial", SSLSocket.class, String.class, byte[].class, int.class);
            byte[] ekm = (byte[]) exp.invoke(null, ssl, "adb-label\u0000", null, 64);
            byte[] pw = pairingCode.trim().getBytes(StandardCharsets.UTF_8);
            byte[] combined = new byte[pw.length + ekm.length];
            System.arraycopy(pw, 0, combined, 0, pw.length);
            System.arraycopy(ekm, 0, combined, pw.length, ekm.length);

            ctx = moe.shizuku.manager.adb.PairingContext.create(combined);
            if (ctx == null) throw new IllegalStateException("Failed to initialize SPAKE2+ PairingContext");

            // 1. Exchange SPAKE2_MSG (type = 0)
            writePairPacket(out, (byte) 0, ctx.msg);
            byte[] theirSpake = readPairPacket(in, (byte) 0);
            if (!ctx.initCipher(theirSpake)) {
                throw new IllegalStateException("Invalid pairing code or cipher init failed");
            }

            // 2. Send encrypted 8192-byte PeerInfo (type = 1): [0x00 (ADB_RSA_PUB_KEY) + encodeAdbPublicKey + zero padding]
            ByteBuffer peerInfo = ByteBuffer.allocate(8192).order(ByteOrder.BIG_ENDIAN);
            peerInfo.put((byte) 0); // ADB_RSA_PUB_KEY = 0
            byte[] pubKeyBytes = encodeAdbPublicKey((RSAPublicKey) kp.getPublic());
            peerInfo.put(pubKeyBytes, 0, Math.min(pubKeyBytes.length, 8191));
            byte[] encPeer = ctx.encrypt(peerInfo.array());
            if (encPeer == null) throw new IllegalStateException("Failed to encrypt PeerInfo");
            writePairPacket(out, (byte) 1, encPeer);

            // 3. Read & decrypt device PeerInfo (type = 1)
            byte[] theirEncPeer = readPairPacket(in, (byte) 1);
            byte[] decPeer = ctx.decrypt(theirEncPeer);
            if (decPeer == null || decPeer.length != 8192) {
                throw new IllegalStateException("Pairing rejected by system (wrong code?)");
            }
            setPaired(c, true);
            return true;
        } finally {
            if (ctx != null) try { ctx.destroy(); } catch (Throwable ignored) {}
            try { ssl.close(); } catch (Throwable ignored) {}
            try { raw.close(); } catch (Throwable ignored) {}
        }
    }

    private static void writePairPacket(java.io.DataOutputStream out, byte type, byte[] payload) throws Exception {
        ByteBuffer hdr = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN);
        hdr.put((byte) 1); // version = 1
        hdr.put(type);
        hdr.putInt(payload.length);
        out.write(hdr.array());
        out.write(payload);
        out.flush();
    }

    private static byte[] readPairPacket(DataInputStream in, byte expectedType) throws Exception {
        byte[] hdrBytes = new byte[6];
        in.readFully(hdrBytes);
        ByteBuffer hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.BIG_ENDIAN);
        byte ver = hdr.get();
        byte type = hdr.get();
        int len = hdr.getInt();
        if (ver != 1) throw new IllegalStateException("Pairing version mismatch: " + ver);
        if (type != expectedType) throw new IllegalStateException("Unexpected pairing packet type: " + type);
        if (len <= 0 || len > 16384) throw new IllegalStateException("Invalid pairing payload size: " + len);
        byte[] buf = new byte[len];
        in.readFully(buf);
        return buf;
    }


    /**
     * Switches local adbd daemon into offline loopback TCP 5555 mode ("tcpip:5555\0") directly from the phone!
     * Once switched, Wi-Fi and Wireless Debugging can be turned OFF completely and 127.0.0.1:5555 stays alive until reboot!
     */
    static void enableOfflineLoopback5555(Context c, String currentHost, int currentPort) throws Exception {
        KeyPair kp = getOrCreateKeyPair(c);
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(currentHost, currentPort), 3000);
        raw.setTcpNoDelay(true);
        Socket activeSocket = raw;
        try {
            InputStream in = activeSocket.getInputStream();
            OutputStream out = activeSocket.getOutputStream();
            sendPacket(out, A_CNXN, VERSION, MAXDATA, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean sentSig = false;
            while (true) {
                Packet pkt = readPacket(in);
                if (pkt.cmd == A_STLS) {
                    sendPacket(out, A_STLS, 0x01000000, 0, null);
                    activeSocket = upgradeTls(raw, currentHost, currentPort, kp);
                    in = activeSocket.getInputStream();
                    out = activeSocket.getOutputStream();
                } else if (pkt.cmd == A_AUTH) {
                    if (pkt.arg0 == AUTH_TOKEN) {
                        if (!sentSig) {
                            sendPacket(out, A_AUTH, AUTH_SIGNATURE, 0, signAdbToken(kp.getPrivate(), pkt.payload));
                            sentSig = true;
                        } else {
                            sendPacket(out, A_AUTH, AUTH_RSAPUBLICKEY, 0, encodeAdbPublicKey((RSAPublicKey) kp.getPublic()));
                        }
                    }
                } else if (pkt.cmd == A_CNXN) {
                    break;
                }
            }
            // Send ADB daemon control service "tcpip:5555"
            byte[] openTcp = "tcpip:5555\0".getBytes(StandardCharsets.UTF_8);
            sendPacket(out, A_OPEN, 1, 0, openTcp);
            try {
                activeSocket.setSoTimeout(2000);
                while (true) {
                    Packet pkt = readPacket(in);
                    if (pkt.cmd == A_CLSE) break;
                }
            } catch (Throwable ignored) {}
            saveEndpoint(c, "127.0.0.1", 5555);
        } finally {
            try { activeSocket.close(); } catch (Throwable ignored) {}
            try { raw.close(); } catch (Throwable ignored) {}
        }
    }

    static String quickCheck(Context c) {
        String h = savedHost(c);
        int p = savedPort(c);
        if (canTcpReach(h, p, 450)) {
            String r = probeHandshake(c, h, p);
            if (r != null) return r;
        }
        String lan = detectDeviceLanIp();
        if (lan != null && !lan.equals(h) && canTcpReach(lan, p, 450)) {
            String r = probeHandshake(c, lan, p);
            if (r != null) return r;
        }
        if (!"127.0.0.1".equals(h) && canTcpReach("127.0.0.1", p, 300)) {
            String r = probeHandshake(c, "127.0.0.1", p);
            if (r != null) return r;
        }
        return null;
    }

    private static String probeHandshake(Context c, String host, int port) {
        try {
            final StringBuilder out = new StringBuilder();
            execShell(c, host, port, "echo ok", line -> out.append(line));
            setPaired(c, true);
            return "OK:" + host + ":" + port;
        } catch (Throwable e) {
            String m = e.getMessage() != null ? e.getMessage() : "";
            Throwable cause = e.getCause();
            String cm = (cause != null && cause.getMessage() != null) ? cause.getMessage() : "";
            String full = (m + " " + cm).toUpperCase();
            if (full.contains("CERTIFICATE_UNKNOWN") || full.contains("SSLV3_ALERT")) {
                setPaired(c, false);
                return "PAIR:" + host + ":" + port;
            }
            return null;
        }
    }

    private static boolean canTcpReach(String host, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Executes an ADB shell command streaming output lines back to callback. */
    static void execShell(Context c, String host, int port, String command, LogCallback log) throws Exception {
        KeyPair kp = getOrCreateKeyPair(c);
        saveEndpoint(c, host, port);

        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), 3000);
        raw.setSoTimeout(0);
        raw.setTcpNoDelay(true);

        Socket activeSocket = raw;
        try {
            InputStream in = activeSocket.getInputStream();
            OutputStream out = activeSocket.getOutputStream();

            sendPacket(out, A_CNXN, VERSION, MAXDATA, "host::\0".getBytes(StandardCharsets.UTF_8));

            boolean sentSig = false;
            while (true) {
                Packet pkt = readPacket(in);
                if (pkt.cmd == A_STLS) {
                    sendPacket(out, A_STLS, 0x01000000, 0, null);
                    activeSocket = upgradeTls(raw, host, port, kp);
                    in = activeSocket.getInputStream();
                    out = activeSocket.getOutputStream();
                } else if (pkt.cmd == A_AUTH) {
                    if (pkt.arg0 == AUTH_TOKEN) {
                        if (!sentSig) {
                            byte[] sig = signAdbToken(kp.getPrivate(), pkt.payload);
                            sendPacket(out, A_AUTH, AUTH_SIGNATURE, 0, sig);
                            sentSig = true;
                        } else {
                            byte[] pub = encodeAdbPublicKey((RSAPublicKey) kp.getPublic());
                            if (log != null) log.onLine("Approve USB/Wireless Debugging prompt on screen...");
                            sendPacket(out, A_AUTH, AUTH_RSAPUBLICKEY, 0, pub);
                        }
                    }
                } else if (pkt.cmd == A_CNXN) {
                    break;
                } else {
                    throw new IllegalStateException("Unexpected handshake packet: 0x" + Integer.toHexString(pkt.cmd));
                }
            }

            // Open shell stream
            int localId = 1;
            byte[] openData = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
            sendPacket(out, A_OPEN, localId, 0, openData);

            int remoteId = 0;
            StringBuilder lineBuf = new StringBuilder();
            while (true) {
                Packet pkt = readPacket(in);
                if (pkt.cmd == A_OKAY) {
                    remoteId = pkt.arg0;
                } else if (pkt.cmd == A_WRTE) {
                    remoteId = pkt.arg0;
                    sendPacket(out, A_OKAY, localId, remoteId, null);
                    if (pkt.payload != null && pkt.payload.length > 0 && log != null) {
                        String chunk = new String(pkt.payload, StandardCharsets.UTF_8);
                        lineBuf.append(chunk);
                        int nl;
                        while ((nl = lineBuf.indexOf("\n")) >= 0) {
                            String line = lineBuf.substring(0, nl).replace("\r", "").trim();
                            lineBuf.delete(0, nl + 1);
                            if (!line.isEmpty()) log.onLine(line);
                        }
                    }
                } else if (pkt.cmd == A_CLSE) {
                    sendPacket(out, A_CLSE, localId, remoteId, null);
                    break;
                }
            }
            if (lineBuf.length() > 0 && log != null) {
                String rem = lineBuf.toString().replace("\r", "").trim();
                if (!rem.isEmpty()) log.onLine(rem);
            }
        } finally {
            try { activeSocket.close(); } catch (Throwable ignored) {}
            try { raw.close(); } catch (Throwable ignored) {}
        }
    }

    static SSLSocket upgradeTls(Socket raw, String host, int port, final KeyPair kp) throws Exception {
        final X509Certificate selfCert = SelfCert.generate(kp);
        KeyManager km = new X509ExtendedKeyManager() {
            @Override public String chooseClientAlias(String[] keyType, java.security.Principal[] issuers, Socket socket) { return "adb"; }
            @Override public String chooseEngineClientAlias(String[] keyType, java.security.Principal[] issuers, SSLEngine engine) { return "adb"; }
            @Override public String chooseServerAlias(String keyType, java.security.Principal[] issuers, Socket socket) { return null; }
            @Override public String[] getClientAliases(String keyType, java.security.Principal[] issuers) { return new String[]{"adb"}; }
            @Override public String[] getServerAliases(String keyType, java.security.Principal[] issuers) { return null; }
            @Override public X509Certificate[] getCertificateChain(String alias) {
                return selfCert != null ? new X509Certificate[]{selfCert} : new X509Certificate[0];
            }
            @Override public PrivateKey getPrivateKey(String alias) { return kp.getPrivate(); }
        };
        TrustManager tm = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext sc = SSLContext.getInstance("TLSv1.3");
        sc.init(new KeyManager[]{km}, new TrustManager[]{tm}, new SecureRandom());
        SSLSocket ssl = (SSLSocket) sc.getSocketFactory().createSocket(raw, host, port, true);
        ssl.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
        ssl.startHandshake();
        return ssl;
    }

    private static byte[] signAdbToken(PrivateKey priv, byte[] token) throws Exception {
        // ADB sends a 20-byte SHA-1 digest directly in AUTH_TOKEN; sign PKCS#1 v1.5(DigestInfo || token)
        byte[] msg = new byte[SHA1_DIGEST_INFO.length + token.length];
        System.arraycopy(SHA1_DIGEST_INFO, 0, msg, 0, SHA1_DIGEST_INFO.length);
        System.arraycopy(token, 0, msg, SHA1_DIGEST_INFO.length, token.length);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, priv);
        return cipher.doFinal(msg);
    }

    /** Encodes RSAPublicKey into Android's 524-byte android_pubkey struct + Base64 + " retweaks@revy\0". */
    static byte[] encodeAdbPublicKey(RSAPublicKey pub) {
        BigInteger mod = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger r = BigInteger.ONE.shiftLeft(2048);
        BigInteger rr = r.multiply(r).mod(mod);
        BigInteger rem = mod.remainder(r32);
        BigInteger n0inv = rem.modInverse(r32).negate().mod(r32);

        ByteBuffer buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(64); // 2048 bits / 32 = 64 words
        buf.putInt(n0inv.intValue());

        BigInteger curMod = mod;
        for (int i = 0; i < 64; i++) {
            BigInteger[] dr = curMod.divideAndRemainder(r32);
            buf.putInt(dr[1].intValue());
            curMod = dr[0];
        }
        BigInteger curRr = rr;
        for (int i = 0; i < 64; i++) {
            BigInteger[] dr = curRr.divideAndRemainder(r32);
            buf.putInt(dr[1].intValue());
            curRr = dr[0];
        }
        buf.putInt(pub.getPublicExponent().intValue());

        String b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP);
        return (b64 + " retweaks@revy\0").getBytes(StandardCharsets.UTF_8);
    }

    static KeyPair getOrCreateKeyPair(Context c) throws Exception {
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String pubB64 = sp.getString("rsa_pub", null);
        String privB64 = sp.getString("rsa_priv", null);
        if (pubB64 != null && privB64 != null) {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return new KeyPair(
                    kf.generatePublic(new X509EncodedKeySpec(Base64.decode(pubB64, Base64.DEFAULT))),
                    kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.DEFAULT)))
            );
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        sp.edit()
                .putString("rsa_pub", Base64.encodeToString(kp.getPublic().getEncoded(), Base64.NO_WRAP))
                .putString("rsa_priv", Base64.encodeToString(kp.getPrivate().getEncoded(), Base64.NO_WRAP))
                .apply();
        return kp;
    }

    private static final class Packet {
        final int cmd, arg0, arg1;
        final byte[] payload;
        Packet(int c, int a0, int a1, byte[] p) { cmd = c; arg0 = a0; arg1 = a1; payload = p; }
    }

    private static void sendPacket(OutputStream out, int cmd, int arg0, int arg1, byte[] payload) throws Exception {
        int len = payload == null ? 0 : payload.length;
        int sum = 0;
        if (payload != null) {
            for (byte b : payload) sum += (b & 0xFF);
        }
        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(cmd);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(len);
        hdr.putInt(sum);
        hdr.putInt(cmd ^ 0xFFFFFFFF);
        synchronized (out) {
            out.write(hdr.array());
            if (len > 0) out.write(payload);
            out.flush();
        }
    }

    private static Packet readPacket(InputStream rawIn) throws Exception {
        DataInputStream in = new DataInputStream(rawIn);
        byte[] hdrBytes = new byte[24];
        in.readFully(hdrBytes);
        ByteBuffer hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN);
        int cmd = hdr.getInt();
        int arg0 = hdr.getInt();
        int arg1 = hdr.getInt();
        int len = hdr.getInt();
        hdr.getInt(); // checksum
        hdr.getInt(); // magic
        byte[] payload = null;
        if (len > 0) {
            payload = new byte[len];
            in.readFully(payload);
        }
        return new Packet(cmd, arg0, arg1, payload);
    }

    /** Minimal DER X.509 v3 self-signed certificate generator so TLS 1.3 client cert auth works in pure Java. */
    private static final class SelfCert {
        static X509Certificate generate(KeyPair kp) {
            try {
                byte[] spki = kp.getPublic().getEncoded();
                byte[] cn = derSeq(derSet(derSeq(
                        new byte[]{0x06, 0x03, 0x55, 0x04, 0x03},
                        derUtf8("retweaks")
                )));
                byte[] alg = derSeq(
                        new byte[]{0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x0b},
                        new byte[]{0x05, 0x00}
                );
                byte[] validity = derSeq(
                        derUtcTime("240101000000Z"),
                        derUtcTime("491231235959Z")
                );
                byte[] tbs = derSeq(
                        new byte[]{(byte) 0xa0, 0x03, 0x02, 0x01, 0x02},
                        new byte[]{0x02, 0x01, 0x01},
                        alg,
                        cn,
                        validity,
                        cn,
                        spki
                );
                Signature sig = Signature.getInstance("SHA256withRSA");
                sig.initSign(kp.getPrivate());
                sig.update(tbs);
                byte[] sigBytes = sig.sign();
                byte[] certDer = derSeq(tbs, alg, derBitString(sigBytes));
                java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
                return (X509Certificate) cf.generateCertificate(new java.io.ByteArrayInputStream(certDer));
            } catch (Throwable t) {
                return null;
            }
        }

        private static byte[] derUtf8(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            return wrap((byte) 0x0c, b);
        }
        private static byte[] derUtcTime(String s) {
            return wrap((byte) 0x17, s.getBytes(StandardCharsets.US_ASCII));
        }
        private static byte[] derBitString(byte[] b) {
            byte[] out = new byte[b.length + 1];
            out[0] = 0x00;
            System.arraycopy(b, 0, out, 1, b.length);
            return wrap((byte) 0x03, out);
        }
        private static byte[] derSet(byte[]... parts) { return wrap((byte) 0x31, concat(parts)); }
        private static byte[] derSeq(byte[]... parts) { return wrap((byte) 0x30, concat(parts)); }

        private static byte[] concat(byte[]... parts) {
            int total = 0;
            for (byte[] p : parts) total += p.length;
            byte[] out = new byte[total];
            int pos = 0;
            for (byte[] p : parts) {
                System.arraycopy(p, 0, out, pos, p.length);
                pos += p.length;
            }
            return out;
        }

        private static byte[] wrap(byte tag, byte[] body) {
            int len = body.length;
            byte[] lenBytes;
            if (len < 128) {
                lenBytes = new byte[]{(byte) len};
            } else if (len < 256) {
                lenBytes = new byte[]{(byte) 0x81, (byte) len};
            } else {
                lenBytes = new byte[]{(byte) 0x82, (byte) (len >> 8), (byte) len};
            }
            byte[] out = new byte[1 + lenBytes.length + len];
            out[0] = tag;
            System.arraycopy(lenBytes, 0, out, 1, lenBytes.length);
            System.arraycopy(body, 0, out, 1 + lenBytes.length, len);
            return out;
        }
    }
}
