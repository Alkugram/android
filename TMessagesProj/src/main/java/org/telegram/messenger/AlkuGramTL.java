/*
 * AlkuGram for Android — encodes and decodes Telegram API objects as JSON from the layer-236 scheme, for plugins'
 * send_request. The scheme (assets/alkugram/tl_scheme_236.tl.gz, a copy of iOS TelegramApi/swift_scheme.tl) must be
 * the layer TLRPC.LAYER talks, or answers holding a changed constructor (user, channel, …) fail to decode.
 * Mirrors iOS AlkuGramTL.swift. A request is {"_": "messages.sendMessage", "peer": …, "message": "…"}. Longs
 * are strings when they do not fit in a 53-bit integer, and are accepted as either strings or numbers.
 */

package org.telegram.messenger;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public final class AlkuGramTL {

    public static final class Failure extends Exception {
        public final String text;

        public Failure(String text) {
            super(text);
            this.text = text;
        }
    }

    static final int VECTOR_ID = 0x1cb5c415;
    static final int BOOL_TRUE_ID = 0x997275b5;
    static final int BOOL_FALSE_ID = 0xbc799737;

    enum Type { INT, LONG, INT128, INT256, DOUBLE, STRING, BYTES, FLAGS, BOOL, TRUE_FLAG, VECTOR, OBJECT, GENERIC }

    static final class Kind {
        final Type type;
        final Kind element;
        final String typeName;

        Kind(Type type, Kind element, String typeName) {
            this.type = type;
            this.element = element;
            this.typeName = typeName;
        }
    }

    static final class Field {
        String name;
        String flagField;
        int flagBit = -1;
        Kind kind;
    }

    static final class Constructor {
        String name;
        int id;
        final ArrayList<Field> fields = new ArrayList<>();
        String result;
        boolean isFunction;
    }

    static final class Schema {
        final HashMap<String, Constructor> byName = new HashMap<>();
        final HashMap<Integer, Constructor> byId = new HashMap<>();
        final HashMap<String, ArrayList<Constructor>> byResult = new HashMap<>();
    }

    private static Schema schema;
    private static boolean schemaLoaded;

    private static synchronized Schema schema() {
        if (!schemaLoaded) {
            schemaLoaded = true;
            schema = loadSchema();
        }
        return schema;
    }

    /**
     * AlkuGram plugins: the TL name and result type behind an Android {@code TLRPC} class name, e.g.
     * {@code TL_contacts_resolveUsername} -> {@code contacts.resolveUsername} returning {@code contacts.ResolvedPeer}.
     */
    public static JSONObject androidClassInfo(String javaName) {
        final Schema schema = schema();
        if (schema == null || javaName == null) {
            return null;
        }
        String base = javaName.startsWith("TL_") ? javaName.substring(3) : javaName;
        final int layer = base.indexOf("_layer");
        if (layer >= 0) {
            base = base.substring(0, layer);
        }
        final ArrayList<String> candidates = new ArrayList<>();
        final int underscore = base.indexOf('_');
        if (underscore >= 0) {
            candidates.add(base.substring(0, underscore) + "." + base.substring(underscore + 1));
        }
        candidates.add(base);
        for (String name : candidates) {
            final Constructor constructor = schema.byName.get(name);
            if (constructor == null) {
                continue;
            }
            // Java initializes every vector field to an empty list; empty optional ones are not sent.
            final JSONArray vectors = new JSONArray();
            final JSONArray optionalVectors = new JSONArray();
            for (Field field : constructor.fields) {
                if (field.kind != null && field.kind.type == Type.VECTOR) {
                    vectors.put(field.name);
                    if (field.flagField != null) {
                        optionalVectors.put(field.name);
                    }
                }
            }
            final JSONObject result = new JSONObject();
            try {
                result.put("name", constructor.name);
                result.put("type", constructor.result);
                result.put("function", constructor.isFunction);
                result.put("vectors", vectors);
                result.put("optionalVectors", optionalVectors);
            } catch (Exception ignore) {
            }
            return result;
        }
        return null;
    }

    public static final class Built {
        public final String name;
        public final byte[] bytes;
        public final Kind result;

        Built(String name, byte[] bytes, Kind result) {
            this.name = name;
            this.bytes = bytes;
            this.result = result;
        }
    }

    public static Built invokeBuffer(Object value) throws Failure {
        final Schema schema = schema();
        if (schema == null) {
            throw new Failure("SCHEMA");
        }
        final JSONObject object = value instanceof JSONObject ? (JSONObject) value : null;
        final String name = object == null ? null : object.optString("_", null);
        final Constructor constructor = name == null ? null : schema.byName.get(name);
        if (constructor == null) {
            throw new Failure("UNKNOWN_METHOD");
        }
        if (!constructor.isFunction) {
            throw new Failure("NOT_A_METHOD");
        }
        final Writer writer = new Writer();
        writeConstructor(constructor, object, schema, writer);
        return new Built(name, writer.toByteArray(), kind(constructor.result));
    }

    /** {@code data} starts with the response's constructor. */
    public static Object readResult(byte[] data, Kind kind) {
        final Schema schema = schema();
        if (schema == null) {
            return null;
        }
        try {
            return read(kind, schema, ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN));
        } catch (Exception e) {
            return null;
        }
    }

    // region Schema

    private static Schema loadSchema() {
        String text = null;
        // The packager stores a .gz asset unpacked under the name without .gz; either form is read.
        for (int attempt = 0; attempt < 2 && text == null; attempt++) {
            try (InputStream input = attempt == 0
                    ? ApplicationLoader.applicationContext.getAssets().open("alkugram/tl_scheme_236.tl")
                    : new GZIPInputStream(ApplicationLoader.applicationContext.getAssets().open("alkugram/tl_scheme_236.tl.gz"))) {
                final ByteArrayOutputStream output = new ByteArrayOutputStream();
                final byte[] buffer = new byte[16384];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    output.write(buffer, 0, read);
                }
                text = output.toString("UTF-8");
            } catch (Exception ignore) {
            }
        }
        if (text == null) {
            FileLog.d("AlkuGramTL: no scheme");
            return null;
        }
        final Schema schema = new Schema();
        boolean isFunction = false;
        for (String rawLine : text.split("\n", -1)) {
            String line = rawLine;
            final int comment = line.indexOf("//");
            if (comment >= 0) {
                line = line.substring(0, comment);
            }
            line = line.trim();
            if (line.equals("---functions---")) {
                isFunction = true;
                continue;
            }
            if (line.equals("---types---")) {
                isFunction = false;
                continue;
            }
            if (!line.endsWith(";") || !line.contains("#")) {
                continue;
            }
            line = line.substring(0, line.length() - 1);
            final Constructor constructor = parseConstructor(line, isFunction);
            if (constructor == null || constructor.name.equals("vector")) {
                continue;
            }
            schema.byName.put(constructor.name, constructor);
            schema.byId.put(constructor.id, constructor);
            ArrayList<Constructor> list = schema.byResult.get(constructor.result);
            if (list == null) {
                schema.byResult.put(constructor.result, list = new ArrayList<>());
            }
            list.add(constructor);
        }
        final Constructor check = schema.byName.get("messages.sendMessage");
        if (check == null || check.id != -17526942) {
            FileLog.d("AlkuGramTL: scheme does not match layer 236");
            return null;
        }
        return schema;
    }

    private static Constructor parseConstructor(String line, boolean isFunction) {
        final int equals = line.lastIndexOf('=');
        if (equals < 0) {
            return null;
        }
        final String result = line.substring(equals + 1).trim();
        final String left = line.substring(0, equals).trim();
        final int hash = left.indexOf('#');
        if (hash < 0) {
            return null;
        }
        final Constructor constructor = new Constructor();
        constructor.name = left.substring(0, hash);
        int index = hash + 1;
        final StringBuilder hex = new StringBuilder();
        while (index < left.length() && Character.digit(left.charAt(index), 16) >= 0) {
            hex.append(left.charAt(index));
            index++;
        }
        if (hex.length() == 0) {
            return null;
        }
        try {
            constructor.id = (int) Long.parseLong(hex.toString(), 16);
        } catch (Exception e) {
            return null;
        }
        String fieldsText = left.substring(index).trim();
        while (fieldsText.startsWith("{") && fieldsText.indexOf('}') >= 0) {
            fieldsText = fieldsText.substring(fieldsText.indexOf('}') + 1).trim();
        }
        for (String token : splitFields(fieldsText)) {
            final int colon = token.indexOf(':');
            if (colon < 0) {
                continue;
            }
            final Field field = new Field();
            field.name = token.substring(0, colon);
            parseTyped(token.substring(colon + 1), field);
            constructor.fields.add(field);
        }
        constructor.result = result;
        constructor.isFunction = isFunction;
        return constructor;
    }

    private static List<String> splitFields(String text) {
        final ArrayList<String> parts = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == '<') {
                depth++;
                current.append(c);
            } else if (c == '>') {
                depth = Math.max(0, depth - 1);
                current.append(c);
            } else if (c == ' ' && depth == 0) {
                if (current.length() > 0) {
                    parts.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) {
            parts.add(current.toString());
        }
        return parts;
    }

    private static final Pattern FLAG_PATTERN = Pattern.compile("^([A-Za-z_][A-Za-z0-9_]*)\\.(\\d+)\\?");

    private static void parseTyped(String raw, Field field) {
        final Matcher matcher = FLAG_PATTERN.matcher(raw);
        if (matcher.find()) {
            field.flagField = matcher.group(1);
            field.flagBit = Integer.parseInt(matcher.group(2));
            field.kind = kind(raw.substring(matcher.end()));
        } else {
            field.kind = kind(raw);
        }
    }

    static Kind kind(String body) {
        if ((body.startsWith("Vector<") || body.startsWith("vector<")) && body.endsWith(">")) {
            return new Kind(Type.VECTOR, kind(body.substring(7, body.length() - 1)), null);
        }
        switch (body) {
            case "int": return new Kind(Type.INT, null, null);
            case "#": return new Kind(Type.FLAGS, null, null);
            case "long": return new Kind(Type.LONG, null, null);
            case "int128": return new Kind(Type.INT128, null, null);
            case "int256": return new Kind(Type.INT256, null, null);
            case "double": return new Kind(Type.DOUBLE, null, null);
            case "string": return new Kind(Type.STRING, null, null);
            case "bytes": return new Kind(Type.BYTES, null, null);
            case "Bool": return new Kind(Type.BOOL, null, null);
            case "true":
            case "True": return new Kind(Type.TRUE_FLAG, null, null);
            case "!X": return new Kind(Type.GENERIC, null, null);
            default: return new Kind(Type.OBJECT, null, body);
        }
    }

    // endregion

    // region Write

    private static final class Writer {
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();

        void int32(int value) {
            output.write(value);
            output.write(value >> 8);
            output.write(value >> 16);
            output.write(value >> 24);
        }

        void int64(long value) {
            int32((int) value);
            int32((int) (value >> 32));
        }

        void raw(byte[] bytes) {
            output.write(bytes, 0, bytes.length);
        }

        /** TL bytes: a length prefix and padding to four bytes. */
        void bytes(byte[] data) {
            int length = data.length;
            int written;
            if (length <= 253) {
                output.write(length);
                written = 1;
            } else {
                output.write(254);
                output.write(length);
                output.write(length >> 8);
                output.write(length >> 16);
                written = 4;
            }
            output.write(data, 0, length);
            written += length;
            while (written % 4 != 0) {
                output.write(0);
                written++;
            }
        }

        byte[] toByteArray() {
            return output.toByteArray();
        }
    }

    private static Object get(JSONObject object, String key) {
        final Object value = object.opt(key);
        return value == JSONObject.NULL ? null : value;
    }

    private static void writeConstructor(Constructor constructor, JSONObject object, Schema schema, Writer writer) throws Failure {
        writer.int32(constructor.id);
        final HashMap<String, Integer> flags = new HashMap<>();
        for (Field field : constructor.fields) {
            if (field.kind.type == Type.FLAGS || field.flagBit < 0 || field.flagField == null) {
                continue;
            }
            if (isPresent(get(object, field.name), field.kind)) {
                flags.put(field.flagField, (flags.containsKey(field.flagField) ? flags.get(field.flagField) : 0) | (1 << field.flagBit));
            }
        }
        for (Field field : constructor.fields) {
            if (field.kind.type != Type.FLAGS) {
                continue;
            }
            int word = flags.containsKey(field.name) ? flags.get(field.name) : 0;
            final Long explicit = integer(get(object, field.name));
            if (explicit != null && explicit >= 0 && explicit <= Integer.MAX_VALUE) {
                word |= (int) (long) explicit;
            }
            flags.put(field.name, word);
        }
        for (Field field : constructor.fields) {
            if (field.kind.type == Type.FLAGS) {
                writer.int32(flags.containsKey(field.name) ? flags.get(field.name) : 0);
                continue;
            }
            if (field.flagBit >= 0) {
                final Integer word = flags.get(field.flagField == null ? "" : field.flagField);
                if (word == null || (word & (1 << field.flagBit)) == 0) {
                    continue;
                }
            }
            if (field.kind.type == Type.TRUE_FLAG) {
                continue;
            }
            Object fieldValue = get(object, field.name);
            if (fieldValue == null && field.name.equals("random_id") && field.kind.type == Type.LONG) {
                fieldValue = Long.toString(Math.abs(new SecureRandom().nextLong()) | 1);
            }
            if (fieldValue == null) {
                throw new Failure("MISSING_" + field.name);
            }
            write(fieldValue, field.kind, schema, writer);
        }
    }

    private static void write(Object value, Kind kind, Schema schema, Writer writer) throws Failure {
        switch (kind.type) {
            case INT: {
                final Long number = integer(value);
                if (number == null) throw new Failure("BAD_INT");
                writer.int32((int) (long) number);
                break;
            }
            case LONG: {
                final Long number = integer(value);
                if (number == null) throw new Failure("BAD_LONG");
                writer.int64(number);
                break;
            }
            case INT128:
                writeWide(value, 16, writer);
                break;
            case INT256:
                writeWide(value, 32, writer);
                break;
            case DOUBLE:
                if (!(value instanceof Number)) throw new Failure("BAD_DOUBLE");
                writer.int64(Double.doubleToRawLongBits(((Number) value).doubleValue()));
                break;
            case STRING:
                if (!(value instanceof String)) throw new Failure("BAD_STRING");
                writer.bytes(((String) value).getBytes(StandardCharsets.UTF_8));
                break;
            case BYTES: {
                if (!(value instanceof String)) throw new Failure("BAD_BYTES");
                final byte[] data;
                try {
                    data = Base64.decode((String) value, Base64.DEFAULT);
                } catch (Exception e) {
                    throw new Failure("BAD_BYTES");
                }
                writer.bytes(data);
                break;
            }
            case FLAGS: {
                final Long number = integer(value);
                if (number == null) throw new Failure("BAD_FLAGS");
                writer.int32((int) (long) number);
                break;
            }
            case BOOL:
                writer.int32(isTruthy(value) ? BOOL_TRUE_ID : BOOL_FALSE_ID);
                break;
            case TRUE_FLAG:
                break;
            case VECTOR: {
                if (!(value instanceof JSONArray)) throw new Failure("BAD_VECTOR");
                final JSONArray items = (JSONArray) value;
                writer.int32(VECTOR_ID);
                writer.int32(items.length());
                for (int i = 0; i < items.length(); i++) {
                    write(items.opt(i), kind.element, schema, writer);
                }
                break;
            }
            case OBJECT:
                writeObject(value, kind.typeName, schema, writer);
                break;
            case GENERIC:
                writeObject(value, "X", schema, writer);
                break;
        }
    }

    private static void writeObject(Object value, String typeName, Schema schema, Writer writer) throws Failure {
        if (value instanceof String) {
            final Constructor constructor = schema.byName.get(value);
            if (constructor != null) {
                final JSONObject object = new JSONObject();
                try {
                    object.put("_", constructor.name);
                } catch (Exception ignore) {
                }
                writeConstructor(constructor, object, schema, writer);
                return;
            }
        }
        if (!(value instanceof JSONObject)) {
            throw new Failure("BAD_OBJECT");
        }
        final JSONObject object = (JSONObject) value;
        final String name = object.optString("_", null);
        Constructor constructor = null;
        if (name != null) {
            constructor = schema.byName.get(name);
        } else {
            final ArrayList<Constructor> only = schema.byResult.get(typeName);
            if (only != null && only.size() == 1) {
                constructor = only.get(0);
            }
        }
        if (constructor == null) {
            throw new Failure("UNKNOWN_CONSTRUCTOR");
        }
        writeConstructor(constructor, object, schema, writer);
    }

    private static void writeWide(Object value, int count, Writer writer) throws Failure {
        if (!(value instanceof String)) throw new Failure("BAD_INT128");
        String hex = (String) value;
        if (hex.startsWith("0x")) {
            hex = hex.substring(2);
        }
        if (hex.length() > count * 2 || !hex.matches("[0-9a-fA-F]*")) {
            throw new Failure("BAD_INT128");
        }
        final StringBuilder padded = new StringBuilder();
        for (int i = hex.length(); i < count * 2; i++) {
            padded.append('0');
        }
        padded.append(hex);
        final byte[] decoded = new byte[count];
        for (int i = 0; i < count; i++) {
            decoded[count - 1 - i] = (byte) Integer.parseInt(padded.substring(i * 2, i * 2 + 2), 16);
        }
        writer.raw(decoded);
    }

    // endregion

    // region Read

    private static Object read(Kind kind, Schema schema, ByteBuffer reader) {
        switch (kind.type) {
            case INT:
            case FLAGS:
                return reader.getInt();
            case LONG:
                return jsonLong(reader.getLong());
            case INT128:
                return readWide(16, reader);
            case INT256:
                return readWide(32, reader);
            case DOUBLE:
                return reader.getDouble();
            case STRING: {
                final byte[] bytes = readBytes(reader);
                return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
            }
            case BYTES: {
                final byte[] bytes = readBytes(reader);
                return bytes == null ? null : Base64.encodeToString(bytes, Base64.NO_WRAP);
            }
            case BOOL: {
                final int id = reader.getInt();
                if (id == BOOL_TRUE_ID) return true;
                if (id == BOOL_FALSE_ID) return false;
                return null;
            }
            case TRUE_FLAG:
                return true;
            case VECTOR: {
                if (reader.getInt() != VECTOR_ID) return null;
                final int count = reader.getInt();
                if (count < 0 || count >= 1_000_000) return null;
                final JSONArray items = new JSONArray();
                for (int i = 0; i < count; i++) {
                    final Object item = read(kind.element, schema, reader);
                    if (item == null) return null;
                    items.put(item);
                }
                return items;
            }
            case OBJECT:
            case GENERIC: {
                final int id = reader.getInt();
                if (id == BOOL_TRUE_ID) return true;
                if (id == BOOL_FALSE_ID) return false;
                if (id == VECTOR_ID) return null;
                final Constructor constructor = schema.byId.get(id);
                return constructor == null ? null : readConstructor(constructor, schema, reader);
            }
        }
        return null;
    }

    private static JSONObject readConstructor(Constructor constructor, Schema schema, ByteBuffer reader) {
        final HashMap<String, Integer> flags = new HashMap<>();
        final JSONObject result = new JSONObject();
        try {
            result.put("_", constructor.name);
            for (Field field : constructor.fields) {
                if (field.kind.type == Type.FLAGS) {
                    final int word = reader.getInt();
                    flags.put(field.name, word);
                    continue;
                }
                if (field.flagBit >= 0 && field.flagField != null) {
                    final Integer word = flags.get(field.flagField);
                    if (word == null || (word & (1 << field.flagBit)) == 0) {
                        continue;
                    }
                }
                if (field.kind.type == Type.TRUE_FLAG) {
                    result.put(field.name, true);
                    continue;
                }
                final Object value = read(field.kind, schema, reader);
                if (value == null) {
                    return null;
                }
                result.put(field.name, value);
            }
        } catch (Exception e) {
            return null;
        }
        return result;
    }

    private static byte[] readBytes(ByteBuffer reader) {
        int length = reader.get() & 0xff;
        int header = 1;
        if (length == 254) {
            length = (reader.get() & 0xff) | ((reader.get() & 0xff) << 8) | ((reader.get() & 0xff) << 16);
            header = 4;
        }
        if (length < 0 || length > reader.remaining()) {
            return null;
        }
        final byte[] data = new byte[length];
        reader.get(data);
        int consumed = header + length;
        while (consumed % 4 != 0) {
            reader.get();
            consumed++;
        }
        return data;
    }

    private static String readWide(int count, ByteBuffer reader) {
        final byte[] data = new byte[count];
        reader.get(data);
        final StringBuilder hex = new StringBuilder();
        for (int i = count - 1; i >= 0; i--) {
            hex.append(String.format("%02x", data[i] & 0xff));
        }
        return hex.toString();
    }

    private static Object jsonLong(long value) {
        if (value >= -9007199254740991L && value <= 9007199254740991L) {
            return value;
        }
        return Long.toString(value);
    }

    // endregion

    // region JSON helpers

    public static Long integer(Object value) {
        if (value instanceof Boolean || value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof String) {
            try {
                return Long.parseLong((String) value);
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    static boolean isTruthy(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        return false;
    }

    private static boolean isPresent(Object value, Kind kind) {
        if (value == null) {
            return false;
        }
        if (kind.type == Type.TRUE_FLAG) {
            return isTruthy(value);
        }
        return true;
    }

    public static String peerKey(String kind, Object raw) {
        final Long number = integer(raw);
        if (number != null) {
            return kind + "#" + number;
        }
        if (raw instanceof String) {
            return kind + "#" + raw;
        }
        return kind + "#?";
    }

    public static String peerKind(String typeName) {
        switch (typeName) {
            case "InputPeer":
            case "InputUser":
            case "InputChannel":
            case "InputDialogPeer":
            case "InputNotifyPeer":
                return typeName;
            default:
                return null;
        }
    }

    /** Replaces dialog ids and @usernames in peer-typed fields. Missing keys throw. */
    public static Object applyingPeers(Object value, HashMap<String, JSONObject> resolved) throws Failure {
        final Schema schema = schema();
        if (schema == null || !(value instanceof JSONObject)) {
            return value;
        }
        final JSONObject object = (JSONObject) value;
        final Constructor constructor = schema.byName.get(object.optString("_", ""));
        if (constructor == null) {
            return value;
        }
        return mapObject(object, constructor, schema, resolved);
    }

    private static JSONObject mapObject(JSONObject object, Constructor constructor, Schema schema, HashMap<String, JSONObject> resolved) throws Failure {
        final JSONObject result;
        try {
            result = new JSONObject(object.toString());
            for (Field field : constructor.fields) {
                final Object current = get(result, field.name);
                if (current == null) {
                    continue;
                }
                result.put(field.name, mapValue(current, field.kind, schema, resolved));
            }
        } catch (Failure failure) {
            throw failure;
        } catch (Exception e) {
            throw new Failure("BAD_REQUEST");
        }
        return result;
    }

    private static Object mapValue(Object value, Kind kind, Schema schema, HashMap<String, JSONObject> resolved) throws Failure {
        switch (kind.type) {
            case OBJECT: {
                if (peerKind(kind.typeName) != null && !(value instanceof JSONObject)) {
                    if (value instanceof String && schema.byName.containsKey(value)) {
                        return value;
                    }
                    final JSONObject replacement = resolved.get(peerKey(kind.typeName, value));
                    if (replacement == null) {
                        throw new Failure("PEER_NOT_FOUND");
                    }
                    return replacement;
                }
                if (value instanceof JSONObject) {
                    final Constructor nested = schema.byName.get(((JSONObject) value).optString("_", ""));
                    if (nested != null) {
                        return mapObject((JSONObject) value, nested, schema, resolved);
                    }
                }
                return value;
            }
            case VECTOR: {
                if (!(value instanceof JSONArray)) {
                    return value;
                }
                final JSONArray items = (JSONArray) value;
                final JSONArray result = new JSONArray();
                for (int i = 0; i < items.length(); i++) {
                    result.put(mapValue(items.opt(i), kind.element, schema, resolved));
                }
                return result;
            }
            case GENERIC:
                if (value instanceof JSONObject) {
                    return mapValue(value, new Kind(Type.OBJECT, null, "X"), schema, resolved);
                }
                return value;
            default:
                return value;
        }
    }

    /** A dialog id or @username standing in for a peer object: {kind, raw}. */
    public static final class Slot {
        public final String kind;
        public final Object raw;

        Slot(String kind, Object raw) {
            this.kind = kind;
            this.raw = raw;
        }
    }

    public static List<Slot> peerSlots(Object value) {
        final ArrayList<Slot> slots = new ArrayList<>();
        final Schema schema = schema();
        if (schema == null || !(value instanceof JSONObject)) {
            return slots;
        }
        final Constructor constructor = schema.byName.get(((JSONObject) value).optString("_", ""));
        if (constructor != null) {
            collect((JSONObject) value, constructor, schema, slots);
        }
        return slots;
    }

    private static void collect(JSONObject object, Constructor constructor, Schema schema, List<Slot> slots) {
        for (Field field : constructor.fields) {
            final Object value = get(object, field.name);
            if (value != null) {
                collectValue(value, field.kind, schema, slots);
            }
        }
    }

    private static void collectValue(Object value, Kind kind, Schema schema, List<Slot> slots) {
        switch (kind.type) {
            case OBJECT:
                if (peerKind(kind.typeName) != null && !(value instanceof JSONObject)) {
                    if (value instanceof String && schema.byName.containsKey(value)) {
                        return;
                    }
                    slots.add(new Slot(kind.typeName, value));
                    return;
                }
                if (value instanceof JSONObject) {
                    final Constructor constructor = schema.byName.get(((JSONObject) value).optString("_", ""));
                    if (constructor != null) {
                        collect((JSONObject) value, constructor, schema, slots);
                    }
                }
                break;
            case VECTOR:
                if (value instanceof JSONArray) {
                    final JSONArray items = (JSONArray) value;
                    for (int i = 0; i < items.length(); i++) {
                        collectValue(items.opt(i), kind.element, schema, slots);
                    }
                }
                break;
            case GENERIC:
                if (value instanceof JSONObject) {
                    collectValue(value, new Kind(Type.OBJECT, null, "X"), schema, slots);
                }
                break;
            default:
                break;
        }
    }

    // endregion
}
