import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PrivChat Zero-Logging RFC 6455 WebSocket Relay Server.
 *
 * Security & privacy design:
 * - Zero access logs, zero request logging, zero IP logging, zero message body logging.
 * - Strictly RAM-only short-lived envelope queue with configurable TTL (default 10 min) and caps.
 * - Per-connection frame size limit, per-recipient queue cap, global queue cap, and rate limiting.
 * - Constant-time HMAC/token verification when RELAY_ACCESS_TOKEN is configured.
 * - Binds to 127.0.0.1 by default behind a no-log reverse proxy (Caddy/nginx) or Tor Onion Service.
 * - Pure JDK 17 standard library (zero external dependencies).
 */
public final class RelayServerMain {
    private static final String WS_MAGIC = "258EAFA5-E914-47DA-9595-C5AB0DC85B11";
    private static final int MAX_FRAME_BYTES = 256 * 1024;
    private static final int MAX_HEADER_BYTES = 8 * 1024;
    private static final int MAX_QUEUED_PER_PEER = 64;
    private static final int MAX_GLOBAL_QUEUED = 4096;
    private static final int MAX_CONCURRENT_CLIENTS = 512;
    private static final int MAX_MESSAGES_PER_WINDOW = 60;
    private static final long RATE_WINDOW_MS = 10_000L;

    private static final Pattern FIELD_TYPE = Pattern.compile("\"type\"\\s*:\\s*\"([A-Z_]{1,24})\"");
    private static final Pattern FIELD_KEY_ID = Pattern.compile("\"keyId\"\\s*:\\s*\"([A-Za-z0-9\\-_]{4,64})\"");
    private static final Pattern FIELD_TO = Pattern.compile("\"to\"\\s*:\\s*\"([A-Za-z0-9\\-_]{4,64})\"");
    private static final Pattern FIELD_TOKEN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]{0,256})\"");

    private final String bindHost;
    private final int port;
    private final long queueTtlMs;
    private final byte[] accessTokenBytes;
    private final Map<String, ClientSession> onlineClients = new ConcurrentHashMap<>();
    private final Map<String, Deque<QueuedEnvelope>> offlineQueues = new ConcurrentHashMap<>();
    private final AtomicInteger activeConnections = new AtomicInteger(0);
    private final AtomicInteger globalQueuedCount = new AtomicInteger(0);
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final ScheduledExecutorService reaper = Executors.newSingleThreadScheduledExecutor();
    private volatile ServerSocket serverSocket;

    private static final class QueuedEnvelope {
        final String payload;
        final long expiresAtMs;

        QueuedEnvelope(String payload, long expiresAtMs) {
            this.payload = payload;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private static final class ClientSession {
        final OutputStream out;
        final Object writeLock = new Object();
        volatile long windowStartMs = System.currentTimeMillis();
        volatile int windowCount = 0;

        ClientSession(OutputStream out) {
            this.out = out;
        }

        boolean allowMessage() {
            long now = System.currentTimeMillis();
            if (now - windowStartMs >= RATE_WINDOW_MS) {
                windowStartMs = now;
                windowCount = 1;
                return true;
            }
            windowCount++;
            return windowCount <= MAX_MESSAGES_PER_WINDOW;
        }

        void sendTextFrame(String text) throws IOException {
            byte[] payload = text.getBytes(StandardCharsets.UTF_8);
            if (payload.length > MAX_FRAME_BYTES) return;
            synchronized (writeLock) {
                out.write(0x81);
                if (payload.length <= 125) {
                    out.write(payload.length);
                } else if (payload.length <= 65535) {
                    out.write(126);
                    out.write((payload.length >>> 8) & 0xFF);
                    out.write(payload.length & 0xFF);
                } else {
                    out.write(127);
                    long len = payload.length;
                    for (int i = 7; i >= 0; i--) {
                        out.write((int) ((len >>> (8 * i)) & 0xFF));
                    }
                }
                out.write(payload);
                out.flush();
            }
        }
    }

    public RelayServerMain(String bindHost, int port, long queueTtlMs, String accessToken) {
        this.bindHost = bindHost;
        this.port = port;
        this.queueTtlMs = queueTtlMs;
        this.accessTokenBytes = (accessToken == null || accessToken.isEmpty())
                ? new byte[0]
                : accessToken.getBytes(StandardCharsets.UTF_8);
    }

    public void start() throws IOException {
        reaper.scheduleAtFixedRate(this::evictExpired, 30, 30, TimeUnit.SECONDS);
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(bindHost, port));

        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "relay-shutdown"));

        while (!serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                if (activeConnections.incrementAndGet() > MAX_CONCURRENT_CLIENTS) {
                    activeConnections.decrementAndGet();
                    quietClose(client);
                    continue;
                }
                workers.execute(() -> handleClient(client));
            } catch (IOException ignored) {
                if (serverSocket.isClosed()) break;
            }
        }
    }

    public void stop() {
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {}
        offlineQueues.clear();
        onlineClients.clear();
        reaper.shutdownNow();
        workers.shutdownNow();
    }

    private void handleClient(Socket socket) {
        String registeredKeyId = null;
        ClientSession session = null;
        try {
            socket.setSoTimeout(30_000);
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();

            String wsKey = performHandshake(in, out);
            if (wsKey == null) {
                quietClose(socket);
                return;
            }
            socket.setSoTimeout(120_000);
            session = new ClientSession(out);

            while (!socket.isClosed()) {
                WsFrame frame = readFrame(in);
                if (frame == null) break;
                if (frame.opcode == 0x08) {
                    break; // Close
                } else if (frame.opcode == 0x09) {
                    sendPong(session, frame.payload);
                    continue;
                } else if (frame.opcode != 0x01) {
                    continue; // Text frames only
                }

                if (!session.allowMessage()) {
                    session.sendTextFrame("{\"type\":\"ERROR\",\"code\":\"RATE_LIMIT\"}");
                    break;
                }

                String text = new String(frame.payload, StandardCharsets.UTF_8);
                String cmd = extractField(FIELD_TYPE, text);
                if ("REGISTER".equals(cmd)) {
                    String candidateKeyId = extractField(FIELD_KEY_ID, text);
                    if (candidateKeyId == null) {
                        session.sendTextFrame("{\"type\":\"ERROR\",\"code\":\"BAD_KEY_ID\"}");
                        break;
                    }
                    if (!verifyOptionalToken(extractField(FIELD_TOKEN, text))) {
                        session.sendTextFrame("{\"type\":\"ERROR\",\"code\":\"UNAUTHORIZED\"}");
                        break;
                    }
                    registeredKeyId = candidateKeyId;
                    onlineClients.put(registeredKeyId, session);
                    session.sendTextFrame("{\"type\":\"REGISTERED\"}");
                    flushOfflineQueue(registeredKeyId, session);
                } else if ("RELAY".equals(cmd)) {
                    if (registeredKeyId == null) {
                        session.sendTextFrame("{\"type\":\"ERROR\",\"code\":\"NOT_REGISTERED\"}");
                        break;
                    }
                    String target = extractField(FIELD_TO, text);
                    if (target == null) {
                        session.sendTextFrame("{\"type\":\"ERROR\",\"code\":\"BAD_TARGET\"}");
                        continue;
                    }
                    forwardOrQueue(target, text);
                } else if ("PING".equals(cmd)) {
                    session.sendTextFrame("{\"type\":\"PONG\"}");
                }
            }
        } catch (IOException ignored) {
            // Deliberately no logging of client IPs, headers, or errors containing user data.
        } finally {
            if (registeredKeyId != null && session != null) {
                onlineClients.remove(registeredKeyId, session);
            }
            activeConnections.decrementAndGet();
            quietClose(socket);
        }
    }

    private void forwardOrQueue(String targetKeyId, String rawEnvelope) {
        ClientSession target = onlineClients.get(targetKeyId);
        if (target != null) {
            try {
                target.sendTextFrame(rawEnvelope);
                return;
            } catch (IOException ignored) {
                onlineClients.remove(targetKeyId, target);
            }
        }
        if (globalQueuedCount.get() >= MAX_GLOBAL_QUEUED) return;
        Deque<QueuedEnvelope> q = offlineQueues.computeIfAbsent(targetKeyId, k -> new ConcurrentLinkedDeque<>());
        synchronized (q) {
            while (q.size() >= MAX_QUEUED_PER_PEER) {
                if (q.pollFirst() != null) globalQueuedCount.decrementAndGet();
            }
            q.addLast(new QueuedEnvelope(rawEnvelope, System.currentTimeMillis() + queueTtlMs));
            globalQueuedCount.incrementAndGet();
        }
    }

    private void flushOfflineQueue(String keyId, ClientSession session) throws IOException {
        Deque<QueuedEnvelope> q = offlineQueues.remove(keyId);
        if (q == null) return;
        long now = System.currentTimeMillis();
        QueuedEnvelope env;
        while ((env = q.pollFirst()) != null) {
            globalQueuedCount.decrementAndGet();
            if (env.expiresAtMs >= now) {
                session.sendTextFrame(env.payload);
            }
        }
    }

    private void evictExpired() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Deque<QueuedEnvelope>> entry : offlineQueues.entrySet()) {
            Deque<QueuedEnvelope> q = entry.getValue();
            synchronized (q) {
                q.removeIf(item -> {
                    if (item.expiresAtMs < now) {
                        globalQueuedCount.decrementAndGet();
                        return true;
                    }
                    return false;
                });
                if (q.isEmpty()) {
                    offlineQueues.remove(entry.getKey(), q);
                }
            }
        }
    }

    private boolean verifyOptionalToken(String provided) {
        if (accessTokenBytes.length == 0) return true;
        if (provided == null) return false;
        byte[] supplied = provided.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(accessTokenBytes, supplied);
    }

    private String performHandshake(InputStream in, OutputStream out) throws IOException {
        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
        int state = 0;
        while (headerBuf.size() < MAX_HEADER_BYTES) {
            int b = in.read();
            if (b == -1) return null;
            headerBuf.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = 0;
            if (state == 4) break;
        }
        String headers = headerBuf.toString(StandardCharsets.ISO_8859_1);
        if (!headers.startsWith("GET ")) return null;
        if (headers.startsWith("GET /health ")) {
            byte[] ok = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK"
                    .getBytes(StandardCharsets.ISO_8859_1);
            out.write(ok);
            out.flush();
            return null;
        }
        String secKey = null;
        for (String line : headers.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Sec-WebSocket-Key")) {
                secKey = line.substring(colon + 1).trim();
                break;
            }
        }
        if (secKey == null || secKey.isEmpty() || secKey.length() > 128) return null;

        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            String accept = Base64.getEncoder().encodeToString(
                    sha1.digest((secKey + WS_MAGIC).getBytes(StandardCharsets.ISO_8859_1))
            );
            String response = "HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
            out.write(response.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            return secKey;
        } catch (Exception e) {
            return null;
        }
    }

    private static final class WsFrame {
        final int opcode;
        final byte[] payload;

        WsFrame(int opcode, byte[] payload) {
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private WsFrame readFrame(InputStream in) throws IOException {
        int b0 = in.read();
        int b1 = in.read();
        if (b0 == -1 || b1 == -1) return null;
        int opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) {
            int hi = in.read();
            int lo = in.read();
            if (hi == -1 || lo == -1) return null;
            len = ((hi & 0xFF) << 8) | (lo & 0xFF);
        } else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) {
                int v = in.read();
                if (v == -1) return null;
                len = (len << 8) | (v & 0xFF);
            }
        }
        if (len < 0 || len > MAX_FRAME_BYTES || !masked) return null; // RFC 6455 requires masked client frames
        byte[] mask = new byte[4];
        readFully(in, mask);
        byte[] payload = new byte[(int) len];
        readFully(in, payload);
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        return new WsFrame(opcode, payload);
    }

    private void sendPong(ClientSession session, byte[] data) throws IOException {
        if (data.length > 125) return;
        synchronized (session.writeLock) {
            session.out.write(0x8A);
            session.out.write(data.length);
            session.out.write(data);
            session.out.flush();
        }
    }

    private static void readFully(InputStream in, byte[] dst) throws IOException {
        int off = 0;
        while (off < dst.length) {
            int r = in.read(dst, off, dst.length - off);
            if (r == -1) throw new IOException("EOF");
            off += r;
        }
    }

    private static String extractField(Pattern pattern, String json) {
        Matcher m = pattern.matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static void quietClose(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {}
        }
    }

    public static void main(String[] args) throws IOException {
        String host = System.getenv().getOrDefault("RELAY_BIND_HOST", "127.0.0.1");
        int port = parseIntEnv("RELAY_PORT", 8080, 1, 65535);
        long ttlSec = parseIntEnv("RELAY_QUEUE_TTL_SECONDS", 600, 30, 86400);
        String token = System.getenv().getOrDefault("RELAY_ACCESS_TOKEN", "");
        if ("RANDOM".equalsIgnoreCase(token)) {
            byte[] rnd = new byte[24];
            new SecureRandom().nextBytes(rnd);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(rnd);
        }
        new RelayServerMain(host, port, ttlSec * 1000L, token).start();
    }

    private static int parseIntEnv(String name, int fallback, int min, int max) {
        try {
            int val = Integer.parseInt(System.getenv().getOrDefault(name, String.valueOf(fallback)));
            return (val >= min && val <= max) ? val : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
