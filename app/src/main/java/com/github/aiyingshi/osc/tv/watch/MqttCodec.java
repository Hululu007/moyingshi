package com.github.aiyingshi.osc.tv.watch;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 手写 MQTT 3.1.1 报文编解码（一起看专用，零新依赖）。
 * 只实现需要的子集：CONNECT（带遗嘱）、SUBSCRIBE、PUBLISH（QoS0/1、retain）、
 * PINGREQ、DISCONNECT；入站解析 CONNACK、PUBLISH、PINGRESP、SUBACK。
 * MQTT over WebSocket 时一个 WS 帧可能含半包或多包，入站用增量缓冲解析。
 */
final class MqttCodec {

    static final int TYPE_CONNACK = 2;
    static final int TYPE_PUBLISH = 3;
    static final int TYPE_PUBACK = 4;
    static final int TYPE_SUBACK = 9;
    static final int TYPE_PINGRESP = 13;

    private MqttCodec() {
    }

    static final class Packet {
        int type;
        boolean retain;
        int qos;
        String topic;
        byte[] payload;
        int returnCode;
        int packetId;
    }

    // ---- 编码 ----

    static byte[] connect(String clientId, String willTopic, String willPayload, int keepAliveSec) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeString(body, "MQTT");
        body.write(0x04); // 协议版本 3.1.1
        body.write(0x26); // willRetain + willFlag + cleanSession（will QoS0）
        body.write((keepAliveSec >> 8) & 0xFF);
        body.write(keepAliveSec & 0xFF);
        writeString(body, clientId);
        writeString(body, willTopic);
        writeString(body, willPayload);
        return frame(0x10, body.toByteArray());
    }

    static byte[] subscribe(int packetId, List<String> topics) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write((packetId >> 8) & 0xFF);
        body.write(packetId & 0xFF);
        for (String topic : topics) {
            writeString(body, topic);
            body.write(0x01); // QoS1
        }
        return frame(0x82, body.toByteArray());
    }

    static byte[] publish(int packetId, String topic, String payload, boolean retain) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeString(body, topic);
        body.write((packetId >> 8) & 0xFF);
        body.write(packetId & 0xFF);
        byte[] data = payload.getBytes(StandardCharsets.UTF_8);
        body.write(data, 0, data.length);
        return frame(retain ? 0x33 : 0x32, body.toByteArray()); // QoS1 (+retain)
    }

    static byte[] puback(int packetId) {
        return new byte[]{0x40, 0x02, (byte) ((packetId >> 8) & 0xFF), (byte) (packetId & 0xFF)};
    }

    static byte[] pingreq() {
        return new byte[]{(byte) 0xC0, 0x00};
    }

    static byte[] disconnect() {
        return new byte[]{(byte) 0xE0, 0x00};
    }

    private static byte[] frame(int header, byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header);
        int remaining = body.length;
        do {
            int digit = remaining % 128;
            remaining /= 128;
            if (remaining > 0) digit |= 0x80;
            out.write(digit);
        } while (remaining > 0);
        out.write(body, 0, body.length);
        return out.toByteArray();
    }

    private static void writeString(ByteArrayOutputStream out, String value) {
        byte[] data = value.getBytes(StandardCharsets.UTF_8);
        out.write((data.length >> 8) & 0xFF);
        out.write(data.length & 0xFF);
        out.write(data, 0, data.length);
    }

    // ---- 解码（增量） ----

    static final class Parser {
        private byte[] buffer = new byte[0];

        /** 喂入一段字节，返回其中完整解析出的报文（可能为空）。 */
        List<Packet> feed(byte[] chunk) {
            byte[] merged = new byte[buffer.length + chunk.length];
            System.arraycopy(buffer, 0, merged, 0, buffer.length);
            System.arraycopy(chunk, 0, merged, buffer.length, chunk.length);
            buffer = merged;
            List<Packet> packets = new ArrayList<>();
            while (true) {
                Packet packet = tryParse();
                if (packet == null) break;
                packets.add(packet);
            }
            return packets;
        }

        private Packet tryParse() {
            if (buffer.length < 2) return null;
            int multiplier = 1;
            int remaining = 0;
            int index = 1;
            int digit;
            do {
                if (index >= buffer.length) return null;
                digit = buffer[index++] & 0xFF;
                remaining += (digit & 0x7F) * multiplier;
                multiplier *= 128;
                if (multiplier > 128 * 128 * 128) { // 畸形长度，丢弃缓冲防死循环
                    buffer = new byte[0];
                    return null;
                }
            } while ((digit & 0x80) != 0);
            if (buffer.length < index + remaining) return null;
            int header = buffer[0] & 0xFF;
            byte[] body = new byte[remaining];
            System.arraycopy(buffer, index, body, 0, remaining);
            byte[] rest = new byte[buffer.length - index - remaining];
            System.arraycopy(buffer, index + remaining, rest, 0, rest.length);
            buffer = rest;
            return decode(header, body);
        }

        private Packet decode(int header, byte[] body) {
            Packet packet = new Packet();
            packet.type = (header >> 4) & 0x0F;
            packet.retain = (header & 0x01) != 0;
            packet.qos = (header >> 1) & 0x03;
            if (packet.type == TYPE_CONNACK && body.length >= 2) {
                packet.returnCode = body[1] & 0xFF;
            } else if (packet.type == TYPE_PUBLISH && body.length >= 2) {
                int topicLength = ((body[0] & 0xFF) << 8) | (body[1] & 0xFF);
                if (body.length < 2 + topicLength) return packet;
                packet.topic = new String(body, 2, topicLength, StandardCharsets.UTF_8);
                int offset = 2 + topicLength;
                if (packet.qos > 0 && body.length >= offset + 2) {
                    packet.packetId = ((body[offset] & 0xFF) << 8) | (body[offset + 1] & 0xFF);
                    offset += 2;
                }
                if (offset > body.length) offset = body.length;
                packet.payload = new byte[body.length - offset];
                System.arraycopy(body, offset, packet.payload, 0, packet.payload.length);
            }
            return packet;
        }
    }
}
