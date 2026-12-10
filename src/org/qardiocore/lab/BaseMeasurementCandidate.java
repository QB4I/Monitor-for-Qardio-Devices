package org.qardiocore.lab;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Read-only candidate for a Qardio Base/B200 JSON measurement.
 *
 * Consumer 2.5.1 static evidence identifies the Base measurement JSON and indicates
 * payload weight is in kg. Hardware behavior remains unverified. This class has no BLE,
 * profile attribution, or body-composition behavior.
 */
public final class BaseMeasurementCandidate {
    public static final String SOURCE_WEIGHT_UNIT = "kg";
    public static final String SOURCE_WEIGHT_UNIT_EVIDENCE =
            "STATIC_CONSUMER_INFERENCE_UNVERIFIED_ON_HARDWARE";
    public static final String DEVICE_TIMESTAMP_STATUS = "UNAVAILABLE_IN_CONSUMER_PARSER";
    private static final int MAX_BYTES = 65536;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_TOKENS = 8192;

    public enum Comparison {
        DIFFERENT_DEVICE_OR_SOURCE_ID,
        DUPLICATE,
        CONFLICTING_SOURCE_ID,
        DEDUPLICATION_HASH_COLLISION,
        CONTENT_FINGERPRINT_COLLISION
    }

    public static final class ParseException extends IllegalArgumentException {
        private final String code;
        ParseException(String code) {
            super(code);
            this.code = code;
        }
        public String code() { return code; }
    }

    private final String deviceIdentity;
    private final String measurementId;
    private final String sourceUserId;
    private final float sourceWeight;
    private final String sourceWeightText;
    private final long hostArrivalEpochMs;
    private final byte[] originalUtf8;
    private final Map<String, String> rootFieldJson;
    private final Map<String, String> unknownFieldJson;
    private final String deduplicationKey;
    private final String deduplicationFingerprint;
    private final String contentFingerprint;
    private final String canonicalSourcePayload;

    private BaseMeasurementCandidate(String deviceIdentity, String measurementId,
            String sourceUserId, float sourceWeight, String sourceWeightText,
            long hostArrivalEpochMs, byte[] originalUtf8, Map<String, String> rootFieldJson,
            Map<String, String> unknownFieldJson, String deduplicationKey,
            String deduplicationFingerprint, String contentFingerprint, String canonicalSourcePayload) {
        this.deviceIdentity = deviceIdentity;
        this.measurementId = measurementId;
        this.sourceUserId = sourceUserId;
        this.sourceWeight = sourceWeight;
        this.sourceWeightText = sourceWeightText;
        this.hostArrivalEpochMs = hostArrivalEpochMs;
        this.originalUtf8 = originalUtf8;
        this.rootFieldJson = Collections.unmodifiableMap(rootFieldJson);
        this.unknownFieldJson = Collections.unmodifiableMap(unknownFieldJson);
        this.deduplicationKey = deduplicationKey;
        this.deduplicationFingerprint = deduplicationFingerprint;
        this.contentFingerprint = contentFingerprint;
        this.canonicalSourcePayload = canonicalSourcePayload;
    }

    public static BaseMeasurementCandidate parse(String deviceIdentity, byte[] utf8,
            long hostArrivalEpochMs) {
        if (deviceIdentity == null || deviceIdentity.trim().isEmpty())
            throw new ParseException("MISSING_DEVICE_IDENTITY");
        if (utf8 == null || utf8.length == 0)
            throw new ParseException("EMPTY_INPUT");
        if (utf8.length > MAX_BYTES)
            throw new ParseException("INPUT_TOO_LARGE");

        byte[] preserved = utf8.clone();
        final String json;
        try {
            json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(preserved)).toString();
        } catch (CharacterCodingException badUtf8) {
            throw new ParseException("INVALID_UTF8");
        }

        Parser parser = new Parser(json);
        JValue parsed = parser.parse();
        if (!(parsed.value instanceof Map))
            throw new ParseException("ROOT_NOT_OBJECT");
        @SuppressWarnings("unchecked")
        Map<String, JValue> fields = (Map<String, JValue>) parsed.value;
        JValue idValue = fields.get("id");
        JValue weightValue = fields.get("weight");
        if (idValue == null || idValue.value == null)
            throw new ParseException("MISSING_ID");
        if (weightValue == null || weightValue.value == null)
            throw new ParseException("MISSING_WEIGHT");

        String id = scalarText(idValue, "INVALID_ID_TYPE");
        if (id.isEmpty())
            throw new ParseException("MISSING_ID");
        String userId = null;
        JValue userValue = fields.get("userid");
        if (userValue != null && userValue.value != null)
            userId = scalarText(userValue, "INVALID_USERID_TYPE");

        String weightText = scalarText(weightValue, "INVALID_WEIGHT");
        final float weight;
        if (!isDecimalWeight(weightText) && !isNonFiniteLiteral(weightText))
            throw new ParseException("INVALID_WEIGHT");
        try {
            weight = Float.parseFloat(weightText);
        } catch (NumberFormatException invalid) {
            throw new ParseException("INVALID_WEIGHT");
        }
        if (Float.isNaN(weight) || Float.isInfinite(weight))
            throw new ParseException("NON_FINITE_WEIGHT");

        Map<String, String> allFields = new TreeMap<String, String>();
        Map<String, String> unknownFields = new TreeMap<String, String>();
        for (Map.Entry<String, JValue> entry : fields.entrySet()) {
            String rawValue = json.substring(entry.getValue().start, entry.getValue().end);
            allFields.put(entry.getKey(), rawValue);
            if (!isKnown(entry.getKey()))
                unknownFields.put(entry.getKey(), rawValue);
        }

        String scopedKey = digest(lengthPrefixed(deviceIdentity, id));
        String stableContent = canonical(parsed);
        String contentHash = digest(stableContent);
        String scopedFingerprint = digest(lengthPrefixed(deviceIdentity, id) + stableContent);
        return new BaseMeasurementCandidate(deviceIdentity, id, userId, weight, weightText,
                hostArrivalEpochMs, preserved, allFields, unknownFields, scopedKey,
                scopedFingerprint, contentHash, stableContent);
    }

    private static String scalarText(JValue value, String errorCode) {
        if (value.value instanceof String) return (String) value.value;
        if (value.value instanceof NumberToken) return ((NumberToken) value.value).text;
        throw new ParseException(errorCode);
    }

    private static boolean isDecimalWeight(String value) {
        return value.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");
    }

    private static boolean isNonFiniteLiteral(String value) {
        return "NaN".equals(value) || "Infinity".equals(value) || "-Infinity".equals(value);
    }

    private static boolean isKnown(String key) {
        return "id".equals(key) || "weight".equals(key) || "userid".equals(key)
                || "fat".equals(key) || "z".equals(key) || "mt".equals(key)
                || "tbw".equals(key) || "bmc".equals(key);
    }

    /** Compare identity and stable source payload; host arrival time is deliberately excluded. */
    public static Comparison compare(BaseMeasurementCandidate first,
            BaseMeasurementCandidate second) {
        if (first == null || second == null) throw new IllegalArgumentException("NULL_CANDIDATE");
        boolean sameIdentity = first.deviceIdentity.equals(second.deviceIdentity)
                && first.measurementId.equals(second.measurementId);
        if (!sameIdentity) {
            if (first.deduplicationKey.equals(second.deduplicationKey))
                return Comparison.DEDUPLICATION_HASH_COLLISION;
            return Comparison.DIFFERENT_DEVICE_OR_SOURCE_ID;
        }
        if (first.canonicalSourcePayload.equals(second.canonicalSourcePayload))
            return Comparison.DUPLICATE;
        if (first.contentFingerprint.equals(second.contentFingerprint))
            return Comparison.CONTENT_FINGERPRINT_COLLISION;
        return Comparison.CONFLICTING_SOURCE_ID;
    }

    public String deviceIdentity() { return deviceIdentity; }
    public String measurementId() { return measurementId; }
    /** Exact JSON string contents or numeric lexeme; never parsed/normalized as a number. */
    public String sourceUserId() { return sourceUserId; }
    public float sourceWeight() { return sourceWeight; }
    public String sourceWeightText() { return sourceWeightText; }
    public String sourceWeightUnit() { return SOURCE_WEIGHT_UNIT; }
    public String sourceWeightUnitEvidence() { return SOURCE_WEIGHT_UNIT_EVIDENCE; }
    public long hostArrivalEpochMs() { return hostArrivalEpochMs; }
    /** Consumer parser supplies no device measurement time; only this host arrival is known. */
    public String deviceTimestampStatus() { return DEVICE_TIMESTAMP_STATUS; }
    public byte[] originalUtf8() { return originalUtf8.clone(); }
    /** Raw JSON value slices for every original top-level field, including unmodeled fields. */
    public Map<String, String> rootFieldJson() { return rootFieldJson; }
    /** Raw JSON value slices for fields this candidate parser does not interpret. */
    public Map<String, String> unknownFieldJson() { return unknownFieldJson; }
    /** Stable dedup identity is scoped to device identity + source measurement ID. */
    public String deduplicationKey() { return deduplicationKey; }
    /** Hash of canonical source JSON; excludes host arrival time. */
    public String deduplicationFingerprint() { return deduplicationFingerprint; }
    public String contentFingerprint() { return contentFingerprint; }
    public String attributionStatus() { return "UNASSIGNED_NO_PROFILE_JOIN"; }

    private static String lengthPrefixed(String a, String b) {
        return a.length() + ":" + a + b.length() + ":" + b;
    }

    private static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder("sha256:");
            for (byte value : hash) out.append(String.format("%02x", value & 255));
            return out.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static String canonical(JValue value) {
        Object raw = value.value;
        if (raw == null) return "null";
        if (raw instanceof String) return quote((String) raw);
        if (raw instanceof NumberToken) return ((NumberToken) raw).text;
        if (raw instanceof Boolean) return raw.toString();
        if (raw instanceof List) {
            @SuppressWarnings("unchecked") List<JValue> list = (List<JValue>) raw;
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) out.append(',');
                out.append(canonical(list.get(i)));
            }
            return out.append(']').toString();
        }
        @SuppressWarnings("unchecked") Map<String, JValue> map = (Map<String, JValue>) raw;
        TreeMap<String, JValue> sorted = new TreeMap<String, JValue>(map);
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, JValue> entry : sorted.entrySet()) {
            if (!first) out.append(',');
            first = false;
            out.append(quote(entry.getKey())).append(':').append(canonical(entry.getValue()));
        }
        return out.append('}').toString();
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private static final class NumberToken {
        final String text;
        NumberToken(String text) { this.text = text; }
    }

    private static final class JValue {
        final Object value;
        final int start;
        final int end;
        JValue(Object value, int start, int end) {
            this.value = value;
            this.start = start;
            this.end = end;
        }
    }

    /** Small strict JSON reader with duplicate-key rejection and bounded nesting/tokens. */
    private static final class Parser {
        final String text;
        int at;
        int tokens;
        Parser(String text) { this.text = text; }

        JValue parse() {
            skipSpace();
            JValue value = value(0);
            skipSpace();
            if (at != text.length()) fail("MALFORMED_JSON");
            return value;
        }

        private JValue value(int depth) {
            if (depth > MAX_DEPTH || ++tokens > MAX_TOKENS) fail("JSON_TOO_COMPLEX");
            skipSpace();
            int start = at;
            if (at >= text.length()) fail("MALFORMED_JSON");
            char c = text.charAt(at);
            Object result;
            if (c == '{') result = object(depth + 1);
            else if (c == '[') result = array(depth + 1);
            else if (c == '"') result = string();
            else if (c == 't') { literal("true"); result = Boolean.TRUE; }
            else if (c == 'f') { literal("false"); result = Boolean.FALSE; }
            else if (c == 'n') { literal("null"); result = null; }
            else if (c == '-' || (c >= '0' && c <= '9')) result = number();
            else { fail("MALFORMED_JSON"); return null; }
            return new JValue(result, start, at);
        }

        private Map<String, JValue> object(int depth) {
            at++;
            skipSpace();
            Map<String, JValue> result = new LinkedHashMap<String, JValue>();
            if (take('}')) return result;
            while (true) {
                skipSpace();
                if (at >= text.length() || text.charAt(at) != '"') fail("MALFORMED_JSON");
                String key = string();
                if (result.containsKey(key)) fail("DUPLICATE_KEY");
                skipSpace();
                require(':');
                JValue item = value(depth);
                result.put(key, item);
                skipSpace();
                if (take('}')) return result;
                require(',');
            }
        }

        private List<JValue> array(int depth) {
            at++;
            skipSpace();
            List<JValue> result = new ArrayList<JValue>();
            if (take(']')) return result;
            while (true) {
                result.add(value(depth));
                skipSpace();
                if (take(']')) return result;
                require(',');
            }
        }

        private String string() {
            require('"');
            StringBuilder out = new StringBuilder();
            while (at < text.length()) {
                char c = text.charAt(at++);
                if (c == '"') return out.toString();
                if (c < 0x20) fail("MALFORMED_JSON");
                if (c != '\\') { out.append(c); continue; }
                if (at >= text.length()) fail("MALFORMED_JSON");
                char e = text.charAt(at++);
                switch (e) {
                    case '"': out.append('"'); break;
                    case '\\': out.append('\\'); break;
                    case '/': out.append('/'); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case 'u':
                        if (at + 4 > text.length()) fail("MALFORMED_JSON");
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            int digit = hexDigit(text.charAt(at++));
                            if (digit < 0) fail("MALFORMED_JSON");
                            code = (code << 4) | digit;
                        }
                        out.append((char) code);
                        break;
                    default: fail("MALFORMED_JSON");
                }
            }
            fail("MALFORMED_JSON");
            return null;
        }

        private NumberToken number() {
            int start = at;
            if (take('-') && at >= text.length()) fail("MALFORMED_JSON");
            if (take('0')) {
                if (at < text.length() && Character.isDigit(text.charAt(at)))
                    fail("MALFORMED_JSON");
            } else {
                if (at >= text.length() || text.charAt(at) < '1' || text.charAt(at) > '9')
                    fail("MALFORMED_JSON");
                while (at < text.length() && isDigit(text.charAt(at))) at++;
            }
            if (take('.')) {
                if (at >= text.length() || !isDigit(text.charAt(at))) fail("MALFORMED_JSON");
                while (at < text.length() && isDigit(text.charAt(at))) at++;
            }
            if (take('e') || take('E')) {
                if (!take('+')) take('-');
                if (at >= text.length() || !isDigit(text.charAt(at))) fail("MALFORMED_JSON");
                while (at < text.length() && isDigit(text.charAt(at))) at++;
            }
            return new NumberToken(text.substring(start, at));
        }

        private void literal(String literal) {
            if (!text.regionMatches(at, literal, 0, literal.length())) fail("MALFORMED_JSON");
            at += literal.length();
        }

        private void skipSpace() {
            while (at < text.length()) {
                char c = text.charAt(at);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') at++;
                else return;
            }
        }

        private void require(char expected) {
            if (!take(expected)) fail("MALFORMED_JSON");
        }

        private boolean take(char expected) {
            if (at < text.length() && text.charAt(at) == expected) { at++; return true; }
            return false;
        }

        private boolean isDigit(char c) { return c >= '0' && c <= '9'; }
        private int hexDigit(char c) {
            if (c >= '0' && c <= '9') return c - '0';
            if (c >= 'a' && c <= 'f') return c - 'a' + 10;
            if (c >= 'A' && c <= 'F') return c - 'A' + 10;
            return -1;
        }

        private void fail(String code) { throw new ParseException(code); }
    }

    private BaseMeasurementCandidate() { throw new AssertionError(); }
}
