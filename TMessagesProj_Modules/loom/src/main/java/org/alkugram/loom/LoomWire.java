package org.alkugram.loom;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The byte format shared with loom_jni.c: little-endian numbers, strings as a u32 length and UTF-8, and values as a
 * tag byte and their payload. Values are plain Java objects: null, Boolean, Long, Double, String, List, Map (a record,
 * in order) and {@link LongList}.
 */
public final class LoomWire {

    private LoomWire() {
    }

    /** A list the engine reads a piece at a time with readRows. */
    public static final class LongList {
        public final long id;
        public final long size;

        public LongList(long id, long size) {
            this.id = id;
            this.size = size;
        }
    }

    private static final int V_NONE = 0, V_BOOL = 1, V_INT = 2, V_NUMBER = 3, V_STRING = 4, V_ITEMS = 5, V_RECORD = 6,
            V_LONG_LIST = 7;

    /** Reads the records the engine wrote. */
    public static final class Reader {
        private final ByteBuffer buffer;

        public Reader(ByteBuffer buffer) {
            this.buffer = buffer.order(ByteOrder.LITTLE_ENDIAN);
        }

        public int u8() {
            return buffer.get() & 0xff;
        }

        public boolean bool() {
            return buffer.get() != 0;
        }

        public int u32() {
            return buffer.getInt();
        }

        public long u64() {
            return buffer.getLong();
        }

        public double f64() {
            return buffer.getDouble();
        }

        public String str() {
            int n = buffer.getInt();
            if (n == 0) {
                return "";
            }
            byte[] bytes = new byte[n];
            buffer.get(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        }

        public void skip(int n) {
            buffer.position(buffer.position() + n);
        }

        public byte[] bytes(int n) {
            byte[] bytes = new byte[n];
            buffer.get(bytes);
            return bytes;
        }

        public Object value() {
            switch (u8()) {
                case V_BOOL:
                    return bool();
                case V_INT:
                    return u64();
                case V_NUMBER:
                    return f64();
                case V_STRING:
                    return str();
                case V_ITEMS: {
                    int n = u32();
                    ArrayList<Object> list = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        list.add(value());
                    }
                    return list;
                }
                case V_RECORD: {
                    int n = u32();
                    LinkedHashMap<String, Object> record = new LinkedHashMap<>();
                    for (int i = 0; i < n; i++) {
                        String name = str();
                        record.put(name, value());
                    }
                    return record;
                }
                case V_LONG_LIST:
                    return new LongList(u64(), u64());
                default:
                    return null;
            }
        }

        public List<Object> values() {
            int n = u32();
            ArrayList<Object> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(value());
            }
            return list;
        }
    }

    /** Writes values for the engine. */
    public static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final ByteBuffer scratch = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);

        public void u8(int v) {
            out.write(v);
        }

        public void u32(int v) {
            scratch.clear();
            scratch.putInt(v);
            out.write(scratch.array(), 0, 4);
        }

        public void u64(long v) {
            scratch.clear();
            scratch.putLong(v);
            out.write(scratch.array(), 0, 8);
        }

        public void f64(double v) {
            u64(Double.doubleToRawLongBits(v));
        }

        public void str(String s) {
            byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
            u32(bytes.length);
            out.write(bytes, 0, bytes.length);
        }

        @SuppressWarnings("unchecked")
        public void value(Object v) {
            if (v == null) {
                u8(V_NONE);
            } else if (v instanceof Boolean) {
                u8(V_BOOL);
                u8((Boolean) v ? 1 : 0);
            } else if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
                u8(V_INT);
                u64(((Number) v).longValue());
            } else if (v instanceof Number) {
                u8(V_NUMBER);
                f64(((Number) v).doubleValue());
            } else if (v instanceof CharSequence) {
                u8(V_STRING);
                str(v.toString());
            } else if (v instanceof List) {
                List<Object> list = (List<Object>) v;
                u8(V_ITEMS);
                u32(list.size());
                for (Object item : list) {
                    value(item);
                }
            } else if (v instanceof Map) {
                Map<String, Object> record = (Map<String, Object>) v;
                u8(V_RECORD);
                u32(record.size());
                for (Map.Entry<String, Object> e : record.entrySet()) {
                    str(e.getKey());
                    value(e.getValue());
                }
            } else if (v instanceof LongList) {
                u8(V_LONG_LIST);
                u64(((LongList) v).id);
                u64(((LongList) v).size);
            } else {
                throw new IllegalArgumentException("not a Loom value: " + v.getClass());
            }
        }

        public byte[] bytes() {
            return out.toByteArray();
        }
    }

    public static byte[] encode(Object value) {
        Writer w = new Writer();
        w.value(value);
        return w.bytes();
    }

    public static byte[] encodeList(List<?> values) {
        Writer w = new Writer();
        w.u32(values == null ? 0 : values.size());
        if (values != null) {
            for (Object v : values) {
                w.value(v);
            }
        }
        return w.bytes();
    }

    public static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** A record from alternating names and values, in order. */
    public static Map<String, Object> record(Object... namesAndValues) {
        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < namesAndValues.length; i += 2) {
            map.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return map;
    }
}
