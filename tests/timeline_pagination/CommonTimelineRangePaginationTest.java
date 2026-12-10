package org.qardiocore.lab;

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONObject;

public final class CommonTimelineRangePaginationTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static JSONObject fact(String device, String source, String session, long timestamp)
            throws Exception {
        return new JSONObject()
                .put("kind", "TEMPERATURE")
                .put("device_identity", device)
                .put("source_event_id", source)
                .put("source_session", session)
                .put("source_hash", "fixture-" + source)
                .put("timestamp_ms", timestamp)
                .put("timestamp_basis", "HOST_ARRIVAL")
                .put("provenance", "TEST_FIXTURE")
                .put("units_qualification", "TEST_FIXTURE")
                .put("values", new JSONObject().put("temperature", 36.1).put("unit", "C"));
    }

    private static void add(ConsumerMeasurementStore store, String device, String source,
                            String session, long timestamp) throws Exception {
        check(store.put(fact(device, source, session, timestamp))
                == ConsumerMeasurementStore.Outcome.ADDED, "fixture should be added: " + source);
    }

    private static Set<String> sources(CommonTimeline.Page page) {
        Set<String> result = new HashSet<>();
        for (JSONObject item : page.items) result.add(item.optString("source_event_id"));
        return result;
    }

    private static void verifyFiltered(CommonTimeline.Page page, long timestamp) {
        for (JSONObject item : page.items) {
            check(item.optLong("timestamp_ms") == timestamp, "range must be inclusive at the boundary");
            check(item.optString("device_identity").equals("TD1261:A"), "device filter applied before limit");
            check(item.optString("source_session").equals("session-A"), "session filter applied before limit");
        }
    }

    public static void main(String[] args) throws Exception {
        File files = new File(args[0]);
        check(files.isDirectory(), "temporary files directory required");
        ConsumerMeasurementStore store = new ConsumerMeasurementStore(files);
        long at = 1_700_000_000_000L;

        add(store, "TD1261:A", "same-time-1", "session-A", at);
        add(store, "TD1261:A", "same-time-2", "session-A", at);
        add(store, "TD1261:A", "same-time-3", "session-A", at);
        add(store, "TD1261:B", "other-device", "session-A", at);
        add(store, "TD1261:A", "other-session", "session-B", at);
        add(store, "TD1261:A", "before-range", "session-A", at - 1);
        add(store, "TD1261:A", "after-range", "session-A", at + 1);

        Set<String> expected = new HashSet<>(Arrays.asList("same-time-1", "same-time-2", "same-time-3"));
        CommonTimeline.Page first = CommonTimeline.queryRangePage(
                files, 0, "", at, at, "TD1261:A", "session-A", 2, false);
        verifyFiltered(first, at);
        check(first.items.size() == 2 && first.hasMore, "first page must contain two matching rows and signal more");
        check(first.nextTimestamp == at, "cursor timestamp must preserve the tied timestamp");
        check(first.nextId.equals(first.items.get(first.items.size() - 1).optString("timeline_id")),
                "cursor id must be the last returned row");

        CommonTimeline.Page second = CommonTimeline.queryRangePage(
                files, first.nextTimestamp, first.nextId, at, at, "TD1261:A", "session-A", 2, false);
        verifyFiltered(second, at);
        check(second.items.size() == 1 && !second.hasMore, "second page must return the remaining tied row");
        Set<String> combined = sources(first);
        combined.addAll(sources(second));
        check(combined.equals(expected), "pagination must return every matching same-time row once");

        CommonTimeline.Page unpaged = CommonTimeline.queryRange(
                files, at, at, "TD1261:A", "session-A", 50, false);
        check(sources(unpaged).equals(expected), "range/device/session filters must exclude neighboring rows");
        check(first.unreadableSources == 0 && second.unreadableSources == 0,
                "fixture must not create unreadable source warnings");

        System.out.println("CommonTimelineRangePaginationTest PASS");
    }
}

