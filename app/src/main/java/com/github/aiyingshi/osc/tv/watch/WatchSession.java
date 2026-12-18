package com.github.aiyingshi.osc.tv.watch;

import android.text.TextUtils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一起看房间会话：主题、消息格式、成员表、房主状态。
 * 协议结构照星辰「一起看」已验证设计重写，主题前缀换咱们自己的 ay/，不互通。
 * 密码仅客户端比对（明文在 state 里），界面需明示此局限。
 */
final class WatchSession implements MqttClient.Listener {

    interface Listener {
        void onConnected();

        void onConnectionLost(boolean reconnecting);

        void onMembersChanged(List<Member> members);

        void onChat(String name, String text);

        /** kind: join / bye */
        void onSystem(String kind, String name);

        /** 客人收到房主完整状态（进房/换集），据此起播。 */
        void onRemoteState(RemoteState state);

        /** 客人收到房主 3 秒 sync，据此校正位置/播放态。 */
        void onRemoteSync(RemoteState state);

        void onRemotePause(long pos);

        void onRemoteResume(long pos);

        void onRemoteSeek(long pos);

        /** 房主收到客人 needstate，应立即回一条 sync（并刷新 state）。 */
        void onNeedState();

        void onPasswordRejected();

        void onHostLeft();
    }

    static final class Member {
        final String clientId;
        String name;
        boolean host;
        boolean online;

        Member(String clientId) {
            this.clientId = clientId;
        }
    }

    static final class RemoteState {
        String url = "";
        String title = "";
        String epName = "";
        int epIndex = -1;
        long pos;
        boolean playing;
        long ts;
        Map<String, String> headers = new HashMap<>();
        List<String> episodes = new ArrayList<>();
    }

    private final Listener listener;
    private final boolean host;
    private final String roomCode;
    private final String nickname;
    private final String password;
    private final String clientId;
    private final String topicMsg;
    private final String topicState;
    private final String topicPresencePrefix;
    private final Map<String, Member> members = new LinkedHashMap<>();

    private MqttClient client;
    private boolean passwordChecked;
    private boolean hostLeftNotified;
    private boolean left;

    WatchSession(Listener listener, boolean host, String roomCode, String nickname, String password) {
        this.listener = listener;
        this.host = host;
        this.roomCode = roomCode;
        this.nickname = TextUtils.isEmpty(nickname) ? "观众" : nickname;
        this.password = password == null ? "" : password;
        this.clientId = newClientId();
        String base = "ay/room/" + roomCode;
        this.topicMsg = base + "/msg";
        this.topicState = base + "/state";
        this.topicPresencePrefix = base + "/p/";
    }

    static String newRoomCode() {
        return String.valueOf(100000 + new SecureRandom().nextInt(900000));
    }

    private static String newClientId() {
        return "ay" + Long.toHexString(new SecureRandom().nextLong() & 0xFFFFFFFFFFFFL);
    }

    boolean isHost() {
        return host;
    }

    String getRoomCode() {
        return roomCode;
    }

    String getNickname() {
        return nickname;
    }

    boolean isConnected() {
        return client != null && client.isConnected();
    }

    void start() {
        String will = presenceJson(false);
        client = new MqttClient(this, clientId, topicPresencePrefix + clientId, will);
        client.connect();
    }

    /** 主动离开：广播 bye、清在线状态（房主同时清 state），再断开。 */
    void leave() {
        if (left) return;
        left = true;
        if (client != null && client.isConnected()) {
            JsonObject bye = baseMessage("bye");
            client.publish(topicMsg, bye.toString(), false);
            client.publish(topicPresencePrefix + clientId, "", true);
            if (host) client.publish(topicState, "", true);
        }
        if (client != null) client.close();
    }

    // ---- 发送 ----

    void sendChat(String text) {
        JsonObject msg = baseMessage("chat");
        msg.addProperty("text", text);
        publish(msg);
    }

    /** 房主发布完整房间状态（retain），客人进房订阅即得。 */
    void publishState(RemoteState state) {
        if (!host || client == null) return;
        client.publish(topicState, stateJson(state, true).toString(), true);
    }

    /** 房主 3 秒 sync 广播。 */
    void broadcastSync(RemoteState state) {
        if (!host) return;
        JsonObject msg = stateJson(state, false);
        msg.addProperty("t", "sync");
        publish(msg);
    }

    void broadcastPlay(RemoteState state) {
        if (!host) return;
        JsonObject msg = stateJson(state, false);
        msg.addProperty("t", "play");
        publish(msg);
        publishState(state);
    }

    void broadcastPause(long pos) {
        if (!host) return;
        JsonObject msg = baseMessage("pause");
        msg.addProperty("pos", pos);
        publish(msg);
    }

    void broadcastResume(long pos) {
        if (!host) return;
        JsonObject msg = baseMessage("resume");
        msg.addProperty("pos", pos);
        publish(msg);
    }

    void broadcastSeek(long pos) {
        if (!host) return;
        JsonObject msg = baseMessage("seek");
        msg.addProperty("pos", pos);
        publish(msg);
    }

    private void publish(JsonObject msg) {
        if (client != null) client.publish(topicMsg, msg.toString(), false);
    }

    private JsonObject baseMessage(String type) {
        JsonObject msg = new JsonObject();
        msg.addProperty("t", type);
        msg.addProperty("from", clientId);
        msg.addProperty("name", nickname);
        return msg;
    }

    private String presenceJson(boolean online) {
        JsonObject json = new JsonObject();
        json.addProperty("name", nickname);
        json.addProperty("host", host);
        json.addProperty("on", online);
        return json.toString();
    }

    private JsonObject stateJson(RemoteState state, boolean withPassword) {
        JsonObject json = baseMessage("state");
        json.addProperty("url", state.url);
        json.addProperty("title", state.title);
        json.addProperty("epName", state.epName);
        json.addProperty("epIndex", state.epIndex);
        json.addProperty("pos", state.pos);
        json.addProperty("playing", state.playing);
        json.addProperty("ts", System.currentTimeMillis());
        if (withPassword) json.addProperty("pwd", password);
        JsonObject headers = new JsonObject();
        if (state.headers != null) {
            for (Map.Entry<String, String> entry : state.headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) headers.addProperty(entry.getKey(), entry.getValue());
            }
        }
        json.add("headers", headers);
        JsonArray episodes = new JsonArray();
        if (state.episodes != null) {
            int limit = Math.min(state.episodes.size(), 500);
            for (int i = 0; i < limit; i++) {
                String name = state.episodes.get(i);
                if (name != null && name.length() > 40) name = name.substring(0, 40);
                episodes.add(name == null ? "" : name);
            }
        }
        json.add("episodes", episodes);
        return json;
    }

    // ---- MqttClient.Listener ----

    @Override
    public void onConnected() {
        List<String> topics = new ArrayList<>();
        topics.add(topicMsg);
        topics.add(topicState);
        topics.add(topicPresencePrefix + "+");
        client.subscribe(topics);
        client.publish(topicPresencePrefix + clientId, presenceJson(true), true);
        publish(baseMessage("join"));
        if (!host) publish(baseMessage("needstate"));
        listener.onConnected();
        if (host) listener.onNeedState(); // 触发房主刷新 state（重连后尤其需要）
    }

    @Override
    public void onConnectionLost(boolean reconnecting) {
        listener.onConnectionLost(reconnecting);
    }

    @Override
    public void onMessage(String topic, String payload) {
        if (left || TextUtils.isEmpty(payload)) {
            if (topic != null && topic.startsWith(topicPresencePrefix) && TextUtils.isEmpty(payload)) {
                String id = topic.substring(topicPresencePrefix.length());
                if (members.remove(id) != null) notifyMembers();
            }
            return;
        }
        JsonObject json;
        try {
            JsonElement element = JsonParser.parseString(payload);
            if (!element.isJsonObject()) return;
            json = element.getAsJsonObject();
        } catch (Exception e) {
            return;
        }
        if (topic.equals(topicState)) {
            handleState(json);
        } else if (topic.startsWith(topicPresencePrefix)) {
            handlePresence(topic.substring(topicPresencePrefix.length()), json);
        } else if (topic.equals(topicMsg)) {
            handleMessage(json);
        }
    }

    private void handleState(JsonObject json) {
        if (host) return;
        if (!passwordChecked) {
            String roomPwd = optString(json, "pwd");
            if (!TextUtils.equals(roomPwd, password)) {
                listener.onPasswordRejected();
                leave();
                return;
            }
            passwordChecked = true;
        }
        listener.onRemoteState(parseState(json));
    }

    private void handlePresence(String id, JsonObject json) {
        Member member = members.get(id);
        if (member == null) {
            member = new Member(id);
            members.put(id, member);
        }
        member.name = optString(json, "name");
        member.host = optBoolean(json, "host");
        member.online = optBoolean(json, "on");
        if (!member.online) members.remove(id);
        notifyMembers();
        if (!host && member.host && !member.online && !hostLeftNotified) {
            hostLeftNotified = true;
            listener.onHostLeft();
        }
    }

    private void handleMessage(JsonObject json) {
        String from = optString(json, "from");
        if (TextUtils.equals(from, clientId)) return;
        String type = optString(json, "t");
        String name = optString(json, "name");
        switch (type) {
            case "join":
                listener.onSystem("join", name);
                break;
            case "bye":
                listener.onSystem("bye", name);
                break;
            case "chat":
                listener.onChat(name, optString(json, "text"));
                break;
            case "play":
                if (!host) listener.onRemoteState(parseState(json));
                break;
            case "sync":
                if (!host) listener.onRemoteSync(parseState(json));
                break;
            case "pause":
                if (!host) listener.onRemotePause(optLong(json, "pos"));
                break;
            case "resume":
                if (!host) listener.onRemoteResume(optLong(json, "pos"));
                break;
            case "seek":
                if (!host) listener.onRemoteSeek(optLong(json, "pos"));
                break;
            case "needstate":
                if (host) listener.onNeedState();
                break;
            default:
                break; // 未知类型忽略（合唱等不实现）
        }
    }

    private RemoteState parseState(JsonObject json) {
        RemoteState state = new RemoteState();
        state.url = optString(json, "url");
        state.title = optString(json, "title");
        state.epName = optString(json, "epName");
        state.epIndex = (int) optLong(json, "epIndex", -1);
        state.pos = optLong(json, "pos");
        state.playing = optBoolean(json, "playing");
        state.ts = optLong(json, "ts");
        JsonElement headers = json.get("headers");
        if (headers != null && headers.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : headers.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    state.headers.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
        }
        JsonElement episodes = json.get("episodes");
        if (episodes != null && episodes.isJsonArray()) {
            for (JsonElement item : episodes.getAsJsonArray()) {
                if (item.isJsonPrimitive()) state.episodes.add(item.getAsString());
            }
        }
        return state;
    }

    private void notifyMembers() {
        List<Member> online = new ArrayList<>();
        for (Member member : members.values()) if (member.online) online.add(member);
        Collections.sort(online, (a, b) -> Boolean.compare(b.host, a.host));
        listener.onMembersChanged(online);
    }

    private static String optString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }

    private static boolean optBoolean(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsBoolean();
    }

    private static long optLong(JsonObject json, String key) {
        return optLong(json, key, 0);
    }

    private static long optLong(JsonObject json, String key, long fallback) {
        JsonElement element = json.get(key);
        try {
            return element != null && element.isJsonPrimitive() ? element.getAsLong() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }
}
