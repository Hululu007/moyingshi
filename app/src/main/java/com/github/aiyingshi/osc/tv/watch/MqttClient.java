package com.github.aiyingshi.osc.tv.watch;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.catvod.crawler.SpiderDebug;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * 一起看的 MQTT over WebSocket 客户端：公共 broker 顺序重试、断线自动重连、
 * 20 秒心跳。回调统一切回主线程。报文编解码见 {@link MqttCodec}。
 */
final class MqttClient {

    interface Listener {
        void onConnected();

        void onMessage(String topic, String payload);

        /** 连接状态变化：connecting=true 正在（重）连，false 已断开且不再重试。 */
        void onConnectionLost(boolean reconnecting);
    }

    // 公共 broker（星辰同款两个，去掉其自建 relay）。国内可达性未验证，靠顺序重试兜底。
    private static final String[] BROKERS = {
            "wss://broker.hivemq.com:8884/mqtt",
            "wss://test.mosquitto.org:8081/mqtt"
    };
    private static final int KEEP_ALIVE_SEC = 30;
    private static final long PING_INTERVAL_MS = 20_000;
    private static final long CONNACK_TIMEOUT_MS = 15_000;

    private final Listener listener;
    private final String clientId;
    private final String willTopic;
    private final String willPayload;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicInteger packetIds = new AtomicInteger(1);
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build();

    private WebSocket socket;
    private MqttCodec.Parser parser;
    private boolean connected;
    private boolean closed;
    private int brokerIndex;
    private int retryCount;
    private boolean retryScheduled;

    private final Runnable pingTask = new Runnable() {
        @Override
        public void run() {
            if (closed || !connected) return;
            send(MqttCodec.pingreq());
            handler.postDelayed(this, PING_INTERVAL_MS);
        }
    };

    private final Runnable connackTimeout = () -> {
        if (!closed && !connected) {
            SpiderDebug.log("watch", "connack timeout, rotate broker");
            failAndRetry();
        }
    };

    MqttClient(Listener listener, String clientId, String willTopic, String willPayload) {
        this.listener = listener;
        this.clientId = clientId;
        this.willTopic = willTopic;
        this.willPayload = willPayload;
    }

    void connect() {
        if (closed) return;
        retryScheduled = false;
        parser = new MqttCodec.Parser();
        String url = BROKERS[brokerIndex % BROKERS.length];
        SpiderDebug.log("watch", "connecting %s attempt=%d", url, retryCount);
        Request request = new Request.Builder()
                .url(url)
                .header("Sec-WebSocket-Protocol", "mqtt")
                .build();
        socket = http.newWebSocket(request, new SocketListener());
        handler.removeCallbacks(connackTimeout);
        handler.postDelayed(connackTimeout, CONNACK_TIMEOUT_MS);
    }

    boolean isConnected() {
        return connected;
    }

    void subscribe(List<String> topics) {
        send(MqttCodec.subscribe(nextPacketId(), topics));
    }

    void publish(String topic, String payload, boolean retain) {
        if (!connected) return;
        send(MqttCodec.publish(nextPacketId(), topic, payload, retain));
    }

    /** 主动关闭：先发 DISCONNECT（遗嘱不触发），不再重连。 */
    void close() {
        if (closed) return;
        closed = true;
        handler.removeCallbacks(pingTask);
        handler.removeCallbacks(connackTimeout);
        if (socket != null) {
            if (connected) send(MqttCodec.disconnect());
            socket.close(1000, "bye");
            socket = null;
        }
        connected = false;
        http.dispatcher().executorService().shutdown();
    }

    private int nextPacketId() {
        int id = packetIds.getAndIncrement() & 0xFFFF;
        return id == 0 ? nextPacketId() : id;
    }

    private void send(byte[] data) {
        WebSocket current = socket;
        if (current != null) current.send(ByteString.of(data));
    }

    private void failAndRetry() {
        if (closed || retryScheduled) return;
        retryScheduled = true;
        boolean wasConnected = connected;
        connected = false;
        handler.removeCallbacks(pingTask);
        handler.removeCallbacks(connackTimeout);
        if (socket != null) {
            socket.cancel();
            socket = null;
        }
        brokerIndex++;
        retryCount++;
        long delay = Math.min(2_000L << Math.min(retryCount - 1, 3), 15_000L);
        handler.post(() -> {
            if (!closed) listener.onConnectionLost(true);
        });
        SpiderDebug.log("watch", "retry in %dms wasConnected=%s", delay, wasConnected);
        handler.postDelayed(this::connect, delay);
    }

    private final class SocketListener extends WebSocketListener {

        @Override
        public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
            send(MqttCodec.connect(clientId, willTopic, willPayload, KEEP_ALIVE_SEC));
        }

        @Override
        public void onMessage(@NonNull WebSocket webSocket, @NonNull ByteString bytes) {
            List<MqttCodec.Packet> packets = parser.feed(bytes.toByteArray());
            for (MqttCodec.Packet packet : packets) handle(packet);
        }

        @Override
        public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
            // 个别 broker 把 MQTT 帧塞进文本帧，按字节同样解析。
            List<MqttCodec.Packet> packets = parser.feed(text.getBytes(StandardCharsets.ISO_8859_1));
            for (MqttCodec.Packet packet : packets) handle(packet);
        }

        @Override
        public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable t, @Nullable Response response) {
            SpiderDebug.log("watch", "socket failure: %s", t.getMessage());
            handler.post(MqttClient.this::failAndRetry);
        }

        @Override
        public void onClosed(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
            if (!closed) handler.post(MqttClient.this::failAndRetry);
        }
    }

    private void handle(MqttCodec.Packet packet) {
        if (packet.type == MqttCodec.TYPE_CONNACK) {
            handler.removeCallbacks(connackTimeout);
            if (packet.returnCode == 0) {
                connected = true;
                retryCount = 0;
                handler.postDelayed(pingTask, PING_INTERVAL_MS);
                handler.post(listener::onConnected);
            } else {
                SpiderDebug.log("watch", "connack refused code=%d", packet.returnCode);
                handler.post(this::failAndRetry);
            }
        } else if (packet.type == MqttCodec.TYPE_PUBLISH) {
            if (packet.qos == 1 && packet.packetId != 0) send(MqttCodec.puback(packet.packetId));
            if (packet.topic == null || packet.payload == null) return;
            String payload = new String(packet.payload, StandardCharsets.UTF_8);
            String topic = packet.topic;
            handler.post(() -> {
                if (!closed) listener.onMessage(topic, payload);
            });
        }
        // PUBACK / SUBACK / PINGRESP 无需处理
    }
}
