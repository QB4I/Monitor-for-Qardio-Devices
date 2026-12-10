package org.qardiocore.lab;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Small, portable manifest embedded as the final entry in Qardio ZIP64 archives. */
public final class PortableArchiveManifest {
    public static final String FORMAT = "QARDIOCORE_PORTABLE_ARCHIVE";
    public static final int VERSION = 1;
    public static final int MAX_MANIFEST_BYTES = 8 * 1024 * 1024;
    public static final int MAX_ENTRIES = 10000;

    public long createdWallMs;
    public final List<Recording> recordings = new ArrayList<>();

    public static final class Recording {
        public String id;
        public String deviceType;
        public String deviceIdentity;
        public long startedWallMs;
        public long endedWallMs;
        public final List<Member> members = new ArrayList<>();
    }

    public static final class Member {
        public String path;
        public long bytes;
        public long modifiedWallMs;
        public String sha256;
    }

    public byte[] encode() throws IOException {
        try {
            validate();
            checkEncodedSize();
            JSONObject root = new JSONObject();
            root.put("format", FORMAT);
            root.put("format_version", VERSION);
            root.put("created_wall_ms", createdWallMs);
            JSONArray groups = new JSONArray();
            for (Recording recording : recordings) {
                JSONObject group = new JSONObject();
                group.put("recording_id", recording.id);
                group.put("device_type", clean(recording.deviceType, 128));
                group.put("device_identity", clean(recording.deviceIdentity, 256));
                group.put("started_wall_ms", recording.startedWallMs);
                group.put("ended_wall_ms", recording.endedWallMs);
                JSONArray files = new JSONArray();
                for (Member member : recording.members) {
                    JSONObject item = new JSONObject();
                    item.put("path", member.path);
                    item.put("bytes", member.bytes);
                    item.put("modified_wall_ms", member.modifiedWallMs);
                    item.put("sha256", member.sha256);
                    files.put(item);
                }
                group.put("members", files);
                groups.put(group);
            }
            root.put("recordings", groups);
            byte[] encoded = root.toString().getBytes("UTF-8");
            if (encoded.length > MAX_MANIFEST_BYTES) throw new IOException("Archive manifest is too large");
            return encoded;
        } catch (JSONException e) {
            throw new IOException("Could not encode archive manifest", e);
        }
    }

    public static PortableArchiveManifest parse(byte[] bytes) throws IOException {
        return parse(bytes, false);
    }

    /** Older diagnostic ZIPs use unrelated manifest schemas; they remain read-only legacy ZIPs. */
    public static PortableArchiveManifest parseOptional(byte[] bytes) throws IOException {
        return parse(bytes, true);
    }

    private static PortableArchiveManifest parse(byte[] bytes, boolean allowLegacy) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_MANIFEST_BYTES)
            throw new IOException("Archive manifest size is invalid");
        try {
            String encoded = new String(bytes, "UTF-8");
            if (!java.util.Arrays.equals(bytes, encoded.getBytes("UTF-8"))) throw new IOException("Manifest is not valid UTF-8");
            checkJsonShape(encoded);
            JSONObject root = new JSONObject(encoded);
            if (!FORMAT.equals(root.optString("format"))) {
                if (allowLegacy) return null;
                throw new IOException("Unsupported Qardio archive format");
            }
            if (root.optInt("format_version") != VERSION)
                throw new IOException("Unsupported Qardio archive format");
            PortableArchiveManifest manifest = new PortableArchiveManifest();
            manifest.createdWallMs = root.getLong("created_wall_ms");
            JSONArray groups = root.getJSONArray("recordings");
            if (groups.length() == 0 || groups.length() > MAX_ENTRIES) throw new IOException("Recording count exceeds the archive limit");
            int count = 0;
            for (int i = 0; i < groups.length(); i++) {
                JSONObject group = groups.getJSONObject(i);
                Recording recording = new Recording();
                recording.id = group.getString("recording_id");
                recording.deviceType = clean(group.optString("device_type"), 128);
                recording.deviceIdentity = clean(group.optString("device_identity"), 256);
                recording.startedWallMs = group.optLong("started_wall_ms");
                recording.endedWallMs = group.optLong("ended_wall_ms");
                JSONArray files = group.getJSONArray("members");
                for (int j = 0; j < files.length(); j++) {
                    if (++count > MAX_ENTRIES) throw new IOException("Archive member count exceeds the limit");
                    JSONObject value = files.getJSONObject(j);
                    Member member = new Member();
                    member.path = value.getString("path");
                    member.bytes = value.getLong("bytes");
                    member.modifiedWallMs = value.optLong("modified_wall_ms");
                    member.sha256 = value.getString("sha256");
                    recording.members.add(member);
                }
                manifest.recordings.add(recording);
            }
            manifest.validate();
            return manifest;
        } catch (JSONException | NumberFormatException e) {
            throw new IOException("Archive manifest is invalid", e);
        }
    }

    /** Count actual JSON fragments before allocating the complete object tree/string. */
    private void checkEncodedSize() throws IOException, JSONException {
        long size = new JSONObject().put("format", FORMAT).put("format_version", VERSION)
                .put("created_wall_ms", createdWallMs).put("recordings", new JSONArray()).toString().getBytes("UTF-8").length;
        boolean firstGroup = true;
        for (Recording recording : recordings) {
            if (!firstGroup) size++;
            firstGroup = false;
            size += new JSONObject().put("recording_id", recording.id).put("device_type", clean(recording.deviceType,128))
                    .put("device_identity", clean(recording.deviceIdentity,256)).put("started_wall_ms",recording.startedWallMs)
                    .put("ended_wall_ms",recording.endedWallMs).put("members",new JSONArray()).toString().getBytes("UTF-8").length;
            boolean firstMember = true;
            for (Member member : recording.members) {
                if (!firstMember) size++;
                firstMember = false;
                size += new JSONObject().put("path",member.path).put("bytes",member.bytes)
                        .put("modified_wall_ms",member.modifiedWallMs).put("sha256",member.sha256).toString().getBytes("UTF-8").length;
                if (size > MAX_MANIFEST_BYTES) throw new IOException("Archive metadata exceeds the 8 MiB safety limit; select fewer recordings");
            }
        }
    }

    /** Bound JSON parser object allocation and recursion before it sees untrusted content. */
    private static void checkJsonShape(String json) throws IOException {
        int depth=0,tokens=0,stringLength=0;boolean quoted=false,escaped=false,primitive=false;
        for(int i=0;i<json.length();i++) {
            char c=json.charAt(i);
            if(quoted) {
                if(++stringLength>8192)throw new IOException("Manifest string exceeds its safety limit");
                if(escaped){escaped=false;continue;}
                if(c=='\\'){escaped=true;continue;}
                if(c=='"')quoted=false;
                continue;
            }
            if(c=='"'){quoted=true;stringLength=0;tokens++;primitive=false;}
            else if(c=='{'||c=='['){if(++depth>8)throw new IOException("Manifest JSON is too deeply nested");tokens++;primitive=false;}
            else if(c=='}'||c==']'){if(--depth<0)throw new IOException("Invalid manifest JSON structure");primitive=false;}
            else if(c==','||c==':'||Character.isWhitespace(c))primitive=false;
            else if(!primitive){tokens++;primitive=true;}
            if(tokens>350000)throw new IOException("Manifest JSON has too many values");
        }
        if(quoted||depth!=0)throw new IOException("Incomplete manifest JSON structure");
    }

    public void validate() throws IOException {
        if (createdWallMs < 0 || recordings.isEmpty() || recordings.size() > MAX_ENTRIES)
            throw new IOException("Archive manifest metadata is invalid");
        Set<String> ids = new HashSet<>();
        Set<String> paths = new HashSet<>();
        Set<String> foldedPaths = new HashSet<>();
        int count = 0;
        for (Recording recording : recordings) {
            if (recording == null || recording.id == null || !recording.id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}") || !ids.add(recording.id))
                throw new IOException("Archive contains an invalid or duplicate recording ID");
            if (recording.startedWallMs < 0 || recording.endedWallMs < recording.startedWallMs || recording.members.isEmpty())
                throw new IOException("Recording metadata is incomplete");
            for (Member member : recording.members) {
                if (++count > MAX_ENTRIES || member == null || member.bytes < 0 || member.modifiedWallMs < 0 ||
                        member.sha256 == null || !member.sha256.matches("[0-9a-f]{64}"))
                    throw new IOException("Archive member metadata is invalid");
                validatePath(member.path);
                String folded = member.path.toLowerCase(Locale.ROOT);
                if (!paths.add(member.path) || !foldedPaths.add(folded)) throw new IOException("Duplicate archive member path");
                String prefix = "recordings/" + recording.id + "/";
                if (!member.path.startsWith(prefix)) throw new IOException("Archive member is outside its recording");
            }
        }
    }

    public static void validatePath(String path) throws IOException {
        if (path == null || path.isEmpty() || path.length() > 1024 || path.charAt(0) == '/' || path.indexOf('\\') >= 0 || path.indexOf('\u0000') >= 0 ||
                path.matches("^[A-Za-z]:.*") || !path.equals(java.text.Normalizer.normalize(path, java.text.Normalizer.Form.NFC)))
            throw new IOException("Unsafe archive path");
        String[] parts = path.split("/", -1);
        if (parts.length > 16) throw new IOException("Archive path is too deep");
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.length() > 200 || part.endsWith(".") || part.endsWith(" "))
                throw new IOException("Unsafe archive path component");
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c < 32 || c == 127) throw new IOException("Control character in archive path");
            }
        }
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.contains("password") || lower.contains("credential") || lower.contains("token") || lower.contains("secret"))
            throw new IOException("Secret-like files cannot be placed in a portable archive");
    }

    private static String clean(String value, int max) throws IOException {
        if (value == null) return "";
        if (value.length() > max) throw new IOException("Archive metadata field exceeds its limit");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\u0000' || (Character.isISOControl(c) && c != '\t')) throw new IOException("Invalid archive metadata field");
        }
        return value;
    }
}
