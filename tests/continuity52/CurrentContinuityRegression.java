package org.qardiocore.lab;

import java.util.Arrays;

/** Focused continuity cases on the real decoder, CRC evidence accumulator, and preview ring. */
public final class CurrentContinuityRegression {

    private static final int PENDING = 1 << 23;
    private static final int RETIRED = 1 << 22;
    private static final int CONFIRMED = 1;
    private static final int RING_SAMPLES = 6180;
    private static final int EVIDENCE_CAPACITY = 64;
    private static final int SAMPLE_RATE = 200;

    @FunctionalInterface
    private interface Case {
        void run() throws Exception;
    }

    private static final class Fixture {
        final CounterEvidence proof = new CounterEvidence(true);
        final CoreDecoder decoder = new CoreDecoder(proof::accountsForCurrent);
        final LiveTail tail = new LiveTail();
        long appended;
        long previewArrivalNs = 10_000_000_000L;
        int previousCounter;
        long previousSeconds;
        long acceptedSamples;

        Fixture() {
            proof.resetStream("first-connection");
        }

        CoreDecoder.Result frame(int counter, long seconds, int samples, boolean valid) {
            check(samples > 0 && samples <= 1275, "invalid test frame length");
            int packets = (samples + 4) / 5;
            byte[] covered = new byte[packets * 20];
            int[] expected = new int[samples];
            for (int i = 0; i < samples; i++) {
                int offset = 4 * i;
                int a = -16000 + ((i + counter) % 271);
                int b = 4000 + ((i * 3 + counter) % 313);
                writeU16(covered, offset, a);
                writeU16(covered, offset + 2, b);
                expected[i] = b - a;
            }
            int lastLength = (samples - (packets - 1) * 5) * 4;
            for (int start = 0; start < samples; start += 5) {
                byte[] packet = Arrays.copyOfRange(covered, 4 * start, 4 * Math.min(samples, start + 5));
                int[] decoded = PreviewDecoder.decode(packet);
                check(decoded.length > 0, "test preview should contain ordered signed pairs");
                previewArrivalNs += decoded.length * 5_000_000L;
                long arrival = previewArrivalNs;
                tail.appendTimed(decoded, false, arrival, arrival + 4, () -> arrival + 8);
                appended += decoded.length;
                check("buffered".equals(decoder.feed(packet).status), "test fragment did not buffer");
            }
            CoreDecoder.Result result = decoder.feed(trailer(covered, packets, lastLength, counter, seconds, 0, valid));
            tail.resolve(result);
            if (valid && !result.duplicate) {
                check(result.accepted, "fixture did not produce accepted CRC-valid ECG: " + result.status);
                check(Arrays.equals(result.differences, expected), "accepted signed differences changed");
                previousCounter = counter;
                previousSeconds = seconds;
                acceptedSamples += result.differences.length;
            }
            return result;
        }

        void continuous(int samples) {
            for (int remaining = samples; remaining > 0; ) {
                int size = Math.min(1020, remaining);
                int next = previousCounter == 65535 ? 1 : previousCounter + 1;
                CoreDecoder.Result result = frame(next, previousSeconds + (size + SAMPLE_RATE - 1) / SAMPLE_RATE,
                        size, true);
                check(!result.breakBefore, "continuous fixture created a new break");
                remaining -= size;
            }
        }

        boolean acc(int counter, long seconds, boolean valid) {
            byte[] fragment = accFragment(9);
            proof.feed(fragment);
            long priorRevision = proof.revision();
            proof.feed(trailer(fragment, 1, fragment.length, counter, seconds, 128, valid));
            return proof.revision() != priorRevision && tail.reconcile(proof);
        }

        boolean retained(long position) {
            int length = tail.snapshot()[1].length;
            return appended - length <= position && position < appended;
        }

        int flag(long position) {
            int[] flags = tail.snapshot()[1];
            long index = position - (appended - flags.length);
            check(index >= 0 && index < flags.length, "assertion referred outside retained preview");
            return flags[(int) index];
        }

        void newConnection(String id) {
            tail.connectionBoundary();
            tail.resolve(decoder.finish());
            decoder.reset();
            proof.resetStream(id);
        }
    }

    private static int completed;

    private static void writeU16(byte[] output, int offset, int data) {
        output[offset] = (byte) data;
        output[offset + 1] = (byte) (data >>> 8);
    }

    private static byte[] trailer(byte[] covered, int count, int last, int counter,
                                  long seconds, int kind, boolean crcValid) {
        byte[] response = new byte[11];
        writeU16(response, 0, CoreDecoder.crc16(covered) ^ (crcValid ? 0 : 1));
        response[2] = (byte) count;
        response[3] = (byte) last;
        writeU16(response, 4, counter);
        for (int i = 0; i < 4; i++) {
            response[6 + i] = (byte) (seconds >>> (i * 8));
        }
        response[10] = (byte) kind;
        return response;
    }

    private static byte[] accFragment(int seed) {
        byte[] data = new byte[18];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (seed + i * 7);
        }
        return data;
    }

    private static void check(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static void run(String name, Case test) throws Exception {
        test.run();
        completed++;
        System.out.println("PASS " + name);
    }

    private static void sameRawAndClock(LiveTail.Snapshot recorded, LiveTail.Snapshot after) {
        check(Arrays.equals(recorded.values, after.values), "evidence modified preview samples or x positions");
        check(recorded.arrivalNs == after.arrivalNs && recorded.decodedNs == after.decodedNs
                && recorded.enqueuedNs == after.enqueuedNs, "proof changed sample arrival or refreshed a stale clock");
    }

    private static void onlyFlagChanged(int[] before, int[] after, int index, int expected) {
        int[] expectedFlags = before.clone();
        expectedFlags[index] = expected;
        check(Arrays.equals(expectedFlags, after), "proof modified flags outside the exact pending ordinal");
    }

    private static Fixture pending() {
        Fixture f = new Fixture();
        CoreDecoder.Result first = f.frame(100, 1000, 5, true);
        CoreDecoder.Result next = f.frame(102, 1005, 5, true);
        check(first.breakBefore && f.flag(0) == 0, "initial decoder boundary is not a displayed gap");
        check(next.sequenceGap && next.breakBefore && next.counterOnlyBreak && !next.counterInterleaved,
                "counter-only gap should be unresolved by the decoder at arrival");
        check(f.flag(5) == PENDING, "the preview must mark only the exact pending boundary");
        return f;
    }

    private static void orderedProofAndIsolation() {
        Fixture f = pending();
        CoreDecoder.Result following = f.frame(104, 1008, 5, true);
        check(following.counterOnlyBreak && f.flag(10) == PENDING, "second counter gap must be independent");
        LiveTail.Snapshot before = f.tail.snapshotTimed();
        check(f.acc(101, 1003, true), "right counter at right time failed to clear");
        LiveTail.Snapshot after = f.tail.snapshotTimed();
        onlyFlagChanged(before.flags, after.flags, 5, 0);
        sameRawAndClock(before, after);
        check(f.flag(10) == PENDING && f.flag(0) == 0, "proof altered another gap or the session start");
        check(f.acc(103, 1007, true) && f.flag(10) == 0, "other gap did not reconcile independently");
        check(f.acceptedSamples == 15, "late proof changed accepted sample count");
    }

    private static void evidenceBeforeTrailer() {
        Fixture f = new Fixture();
        f.frame(100, 1000, 3, true);
        check(!f.acc(101, 1002, true), "no rendered boundary can be cleared before it exists");
        CoreDecoder.Result next = f.frame(102, 1005, 7, true);
        check(next.sequenceGap && next.counterInterleaved && !next.breakBefore && !next.counterOnlyBreak,
                "available exact proof should prevent a counter break at arrival");
        check(f.flag(3) == 0 && f.flag(0) == 0, "preview introduced an unrelated break");
    }

    private static void corruptionAndTrueBreak() {
        Fixture f = new Fixture();
        f.frame(100, 1000, 5, true);
        CoreDecoder.Result lost = f.frame(101, 1005, 5, false);
        check(!lost.accepted && "crc_mismatch".equals(lost.status), "fixture lacks a true CRC rejection");
        check(f.acceptedSamples == 5 && f.flag(5) == LiveTail.REJECTED_PREVIEW, "rejected ECG was retained as valid");
        LiveTail.Snapshot afterReject = f.tail.snapshotTimed();
        float[] display = new float[afterReject.values.length];
        LiveTail.hideRejected(display, afterReject.flags);
        check(Float.isNaN(display[5]) && Float.isNaN(display[9]) && !Float.isNaN(display[4]),
                "only rejected slots should disappear in the live drawing input");
        CoreDecoder.Result after = f.frame(102, 1010, 5, true);
        check(after.breakBefore && !after.counterOnlyBreak && f.flag(10) == CONFIRMED, "true break became pending");
        check(!f.acc(101, 1005, true) && f.flag(10) == CONFIRMED, "ACC reopened a known ECG failure");
    }

    private static void invalidStaleAndDuplicateProof() {
        Fixture f = pending();
        long revision = f.proof.revision();
        check(!f.acc(101, 1003, false) && f.proof.revision() == revision && f.flag(5) == PENDING,
                "CRC-invalid ACC created proof");
        check(!f.acc(101, 990, true) && !f.acc(101, 1007, true) && f.flag(5) == PENDING,
                "same counter from the wrong time cleared a mark");
        check(!f.acc(99, 1003, true) && f.flag(5) == PENDING, "unrelated counter cleared the boundary");
        check(f.acc(101, 1003, true), "fresh exact proof did not clear the boundary");
        revision = f.proof.revision();
        LiveTail.Snapshot once = f.tail.snapshotTimed();
        check(!f.acc(101, 1003, true) && f.proof.revision() == revision, "duplicate proof published a revision");
        check(Arrays.equals(once.flags, f.tail.snapshotTimed().flags) && f.flag(5) == 0,
                "duplicate proof changed the existing geometry");
    }

    private static void reorderedEvidenceAndWrap() {
        Fixture f = new Fixture();
        f.frame(65535, 1000, 4, true);
        CoreDecoder.Result shared = f.frame(3, 1005, 4, true);
        check(shared.counterOnlyBreak && f.flag(4) == PENDING, "wrapped partial gap not recognized");
        check(!f.acc(2, 1003, true) && f.flag(4) == PENDING, "partial reordered proof cleared too early");
        check(!f.acc(2, 1003, true) && f.flag(4) == PENDING, "duplicate partial proof cleared too early");
        check(f.acc(1, 1002, true) && f.flag(4) == 0, "complete reordered proof did not clear");
        Fixture ordered = new Fixture();
        ordered.frame(65535, 1000, 4, true);
        ordered.frame(3, 1005, 4, true);
        check(!ordered.acc(1, 1002, true) && ordered.acc(2, 1003, true), "ordered proof check failed");
        check(Arrays.deepEquals(f.tail.snapshot(), ordered.tail.snapshot()), "complete proof order changed output");
    }

    private static void reorderedFragmentsFailCrc() {
        Fixture f = pending();
        byte[] a = accFragment(11);
        byte[] b = accFragment(77);
        byte[] forward = new byte[36];
        System.arraycopy(a, 0, forward, 0, 18);
        System.arraycopy(b, 0, forward, 18, 18);
        f.proof.feed(b);
        f.proof.feed(a);
        long revision = f.proof.revision();
        f.proof.feed(trailer(forward, 2, 18, 101, 1003, 128, true));
        check(f.proof.revision() == revision && !f.tail.reconcile(f.proof) && f.flag(5) == PENDING,
                "fragment reorder bypassed full payload CRC");
        f.proof.feed(a);
        f.proof.feed(b);
        f.proof.feed(trailer(forward, 2, 18, 101, 1003, 128, true));
        check(f.proof.revision() == revision + 1 && f.tail.reconcile(f.proof) && f.flag(5) == 0,
                "correct two-fragment proof failed after bad CRC");
    }

    private static void historicalDelayRange() {
        for (int elapsedSamples : new int[]{4600, 4664, 5364, 5400, 5800, 5900}) {
            Fixture f = pending();
            long trailerTime = f.previewArrivalNs;
            f.continuous(elapsedSamples);
            check(f.previewArrivalNs - trailerTime == elapsedSamples * 5_000_000L, "fixture wall timing mismatch");
            check(f.retained(5) && f.flag(5) == PENDING, "23–27 s marker lost prematurely");
            check(f.appended - 5 > 1600 && f.appended - 5 <= 6000, "viewport age assumptions changed");
            LiveTail.Snapshot before = f.tail.snapshotTimed();
            int retainedIndex = (int) (5 - (f.appended - before.flags.length));
            check(f.acc(101, 1003, true), "valid 23–27 s proof did not clear retained position");
            LiveTail.Snapshot after = f.tail.snapshotTimed();
            onlyFlagChanged(before.flags, after.flags, retainedIndex, 0);
            sameRawAndClock(before, after);
        }
    }

    private static void exactRetentionBoundary() {
        Fixture oldest = pending();
        oldest.continuous(RING_SAMPLES - 5);
        check(oldest.retained(5) && oldest.tail.snapshot()[1][0] == PENDING, "last retained position not at ring edge");
        check(oldest.acc(101, 1003, true) && oldest.tail.snapshot()[1][0] == 0, "oldest eligible position failed to clear");

        Fixture expired = pending();
        expired.continuous(RING_SAMPLES - 4);
        check(!expired.retained(5), "first-evicted position still present");
        LiveTail.Snapshot before = expired.tail.snapshotTimed();
        check(!expired.acc(101, 1003, true), "expired ordinal returned a correction");
        LiveTail.Snapshot after = expired.tail.snapshotTimed();
        sameRawAndClock(before, after);
        check(Arrays.equals(before.flags, after.flags), "expired proof changed a reused slot");
    }

    private static void markCapacity() {
        Fixture f = new Fixture();
        f.frame(100, 1000, 1, true);
        for (int i = 1; i <= RING_SAMPLES + 2; i++) {
            CoreDecoder.Result r = f.frame(100 + (2 * i), 1000 + i, 1, true);
            check(r.counterOnlyBreak, "fixture stopped generating eligible counter marks");
        }
        LiveTail.Snapshot retained = f.tail.snapshotTimed();
        check(retained.values.length == RING_SAMPLES && retained.pendingContinuityBoundaries == RING_SAMPLES,
                "every retained pending boundary must remain eligible, without exceeding ring capacity");
        int oldest = (int) (f.appended - RING_SAMPLES);
        check(!f.retained(oldest - 1) && f.retained(oldest), "test must cross the actual retention boundary");
        int expiredCounter = 100 + 2 * (oldest - 1) - 1;
        check(!f.acc(expiredCounter, 1000 + oldest - 2, true), "evicted marker reopened a reused slot");
        check(Arrays.equals(retained.flags, f.tail.snapshotTimed().flags), "evicted proof changed another slot");
        int retainedCounter = 100 + 2 * oldest - 1;
        check(f.acc(retainedCounter, 1000 + oldest - 1, true), "oldest retained pending slot lost eligibility");
        LiveTail.Snapshot corrected = f.tail.snapshotTimed();
        onlyFlagChanged(retained.flags, corrected.flags, 0, 0);
        sameRawAndClock(retained, corrected);
        check(corrected.pendingContinuityBoundaries == RING_SAMPLES - 1, "retained state was over-cleared");
    }

    private static void proofBeyondObservedDelay() {
        Fixture stillVisible = pending();
        stillVisible.continuous(3000);
        stillVisible.previewArrivalNs += 30_000_000_000L;
        LiveTail.Snapshot before = stillVisible.tail.snapshotTimed();
        check(stillVisible.retained(5) && stillVisible.flag(5) == PENDING
                && !stillVisible.tail.reconcile(stillVisible.proof), "45 s alone cannot resolve or retire a held sample");
        check(stillVisible.acc(101, 1003, true), "45 s proof failed for a still-retained sample");
        LiveTail.Snapshot after = stillVisible.tail.snapshotTimed();
        onlyFlagChanged(before.flags, after.flags, 5, 0);
        sameRawAndClock(before, after);

        Fixture evicted = pending();
        evicted.continuous(9000);
        check(!evicted.retained(5), "45 s with continuing input must evict the earlier position");
        LiveTail.Snapshot cropped = evicted.tail.snapshotTimed();
        check(!evicted.acc(101, 1003, true), "45 s progress changed a reused slot");
        check(Arrays.equals(cropped.flags, evicted.tail.snapshotTimed().flags), "expired evidence changed the viewport");
    }

    private static void snapshotRecreation() {
        Fixture f = pending();
        check(!f.frame(103, 1010, 5, false).accepted, "recreation fixture lacks a genuine reject");
        check(f.frame(104, 1015, 5, true).breakBefore && f.flag(15) == CONFIRMED,
                "recreation fixture lacks a confirmed break");
        LiveTail.Snapshot oldView = f.tail.snapshotTimed();
        LiveTail.Snapshot recreated = f.tail.snapshotTimed();
        check(Arrays.equals(oldView.flags, recreated.flags)
                && oldView.pendingContinuityBoundaries == 1 && recreated.pendingContinuityBoundaries == 1
                && recreated.confirmedGapBoundaries == 1, "recreated view lost boundary provenance");
        sameRawAndClock(oldView, recreated);
        oldView.values[0] = 0;
        oldView.flags[5] = 0;
        LiveTail.Snapshot isolated = f.tail.snapshotTimed();
        check(Arrays.equals(recreated.values, isolated.values)
                && Arrays.equals(recreated.flags, isolated.flags), "old view can mutate new snapshots");
        check(f.acc(101, 1003, true), "recreated snapshot could not receive proof");
        LiveTail.Snapshot corrected = f.tail.snapshotTimed();
        onlyFlagChanged(recreated.flags, corrected.flags, 5, 0);
        check(corrected.pendingContinuityBoundaries == 0 && corrected.confirmedGapBoundaries == 1,
                "view recreation lost distinction between confirmed and provisional");
        sameRawAndClock(recreated, corrected);
    }

    private static void evidenceCapacity() {
        Fixture f = new Fixture();
        f.frame(100, 1000, 3, true);
        check(!f.acc(101, 1002, true) && f.proof.accountsForCurrent(100, 102, 1000, 1005),
                "initial ACC witness was not retained");
        for (int i = 0; i < EVIDENCE_CAPACITY; i++) {
            check(!f.acc(1000 + i, 2000 + i, true), "unrelated proof changed a nonexistent gap");
        }
        check(!f.proof.accountsForCurrent(100, 102, 1000, 1005), "streaming proof set retained beyond capacity");
        CoreDecoder.Result result = f.frame(102, 1005, 3, true);
        check(result.counterOnlyBreak && f.flag(3) == PENDING, "evicted proof was treated as available");
        check(f.acc(101, 1002, true) && f.flag(3) == 0, "reacquired exact proof could not reconcile after eviction");
    }

    private static void reconnectAndEpochIsolation() {
        Fixture f = pending();
        f.newConnection("second-connection");
        check(f.flag(5) == RETIRED, "a closed connection kept an obsolete pending marker");
        check(!f.acc(101, 1003, true) && f.flag(5) == RETIRED, "same-looking proof crossed a connection boundary");
        CoreDecoder.Result restart = f.frame(102, 1005, 5, true);
        check(restart.breakBefore && !restart.sequenceGap && f.flag(10) == CONFIRMED,
                "first frame of the new connection lost its hard break");
        check(f.flag(0) == 0, "reconnect marked the previous session start as a gap");
    }

    private static void stopBeforeProof() {
        Fixture f = pending();
        CoreDecoder.Result finish = f.decoder.finish();
        check("idle".equals(finish.status), "stop fixture added an unsupported partial envelope");
        f.tail.resolve(finish);
        LiveTail.Snapshot before = f.tail.snapshotTimed();
        check(f.tail.finalizePending(), "pending accepted position did not retire at Stop");
        LiveTail.Snapshot after = f.tail.snapshotTimed();
        onlyFlagChanged(before.flags, after.flags, 5, RETIRED);
        sameRawAndClock(before, after);
        check(!f.acc(101, 1003, true) && f.flag(5) == RETIRED, "closed preview reopened on delayed proof");
        check(!f.tail.finalizePending() && Arrays.equals(after.flags, f.tail.snapshotTimed().flags),
                "repeat Stop changed retired geometry");
    }

    private static void unresolvedForever() {
        Fixture f = pending();
        f.continuous(5400);
        check(!f.tail.reconcile(f.proof) && f.flag(5) == PENDING, "elapsed time alone gave proof of continuity");
        f.continuous(1000);
        check(!f.retained(5) && !f.tail.reconcile(f.proof), "unresolved boundary affected future data after eviction");
        int[][] view = f.tail.snapshot();
        check(view[0].length == RING_SAMPLES && view[1].length == RING_SAMPLES,
                "preview exceeded its fixed buffer");
    }

    @FunctionalInterface
    private interface Projection {
        float[] render(int[] raw, int[] boundaries, boolean rawMode);
    }

    private static void displayBoundaries() {
        int[] raw = new int[600];
        int iBreak = 230;
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (i < iBreak ? 1800 : -900) + (i * 43) % 79;
        }
        int[] original = raw.clone();
        int[] open = new int[raw.length];
        int[] pending = open.clone();
        int[] retired = open.clone();
        int[] hard = open.clone();
        int[] rejected = open.clone();
        pending[iBreak] = PENDING;
        retired[iBreak] = RETIRED;
        hard[iBreak] = CONFIRMED;
        rejected[iBreak] = LiveTail.REJECTED_PREVIEW;
        Projection[] projections = {
            (x, flags, rawMode) -> new DisplayPipeline().process(x, flags, rawMode),
            DisplayBaseline::render,
            LiveDisplayProjection::render
        };
        String[] names = {"causal", "median", "online Stable"};
        for (int p = 0; p < projections.length; p++) {
            Projection projector = projections[p];
            float[] continuous = projector.render(raw, open, false);
            float[] split = projector.render(raw, hard, false);
            check(!Arrays.equals(continuous, split), names[p] + " fixture cannot distinguish real resets");
            check(Arrays.equals(split, projector.render(raw, rejected, false)),
                    names[p] + " no longer splits at a rejected preview region");
            check(Arrays.equals(continuous, projector.render(raw, pending, false))
                    && Arrays.equals(continuous, projector.render(raw, retired, false)),
                    names[p] + " uncertain split does not follow the expected baseline policy");
            float[] fromRaw = projector.render(raw, pending, true);
            for (int i = 0; i < raw.length; i++) {
                check(fromRaw[i] == original[i], names[p] + " changed a value in RAW mode");
            }
        }
        check(Arrays.equals(raw, original), "display projection mutated accepted counts");
    }

    private static void stopAfterProof() {
        Fixture f = pending();
        check(f.acc(101, 1003, true), "prestop proof did not clear the verified marker");
        LiveTail.Snapshot resolved = f.tail.snapshotTimed();
        f.tail.resolve(f.decoder.finish());
        check(!f.tail.finalizePending(), "already proved position should require no Stop retirement");
        LiveTail.Snapshot closed = f.tail.snapshotTimed();
        sameRawAndClock(resolved, closed);
        check(f.flag(5) == 0 && Arrays.equals(resolved.flags, closed.flags),
                "stop revived uncertainty that had resolved before closure");
    }

    private static void firstPacketAndFirstAcceptedFrame() {
        Fixture f = new Fixture();
        byte[] packet = new byte[]{(byte) 0xf0, (byte) 0xff, 100, 0};
        byte[] covered = Arrays.copyOf(packet, 20);
        int[] values = PreviewDecoder.decode(packet);
        f.tail.appendTimed(values, false, 1_000_000L, 1_000_004L, () -> 1_000_008L);
        f.appended += values.length;
        LiveTail.Snapshot provisional = f.tail.snapshotTimed();
        check(provisional.values.length == 1 && provisional.flags[0] == 0
                && provisional.confirmedGapBoundaries == 0 && provisional.pendingContinuityBoundaries == 0,
                "first unverified point was mislabeled as a gap");
        check("buffered".equals(f.decoder.feed(packet).status), "fixture packet not buffered");
        CoreDecoder.Result first = f.decoder.feed(trailer(covered, 1, packet.length, 100, 1000, 0, true));
        check(first.accepted && first.breakBefore && !first.counterOnlyBreak,
                "saved decoder must preserve its initial boundary semantics");
        f.tail.resolve(first);
        LiveTail.Snapshot accepted = f.tail.snapshotTimed();
        check(accepted.flags[0] == 0 && accepted.confirmedGapBoundaries == 0
                && accepted.pendingContinuityBoundaries == 0, "first verified sample was mislabeled as a gap");
        sameRawAndClock(provisional, accepted);
        check(new DisplayPipeline().process(accepted.values, accepted.flags, false)[0] == 0,
                "first live sample must initialize the baseline without a gap flag");
        check(new DisplayPipeline().process(accepted.values, accepted.flags, true)[0] == accepted.values[0],
                "live initial sample changed under RAW display");
    }

    private static void firstResolveWithCounterOnlyBreak() {
        Fixture f = new Fixture();
        f.frame(100, 1000, 5, true);
        // Keep decoder history but start a new local preview with no accepted predecessor.
        f.tail.clear();
        f.appended = 0;
        CoreDecoder.Result first = f.frame(102, 1005, 5, true);
        check(first.accepted && first.counterOnlyBreak && first.breakBefore, "first-frame pending witness missing");
        check(f.flag(0) == 0 && f.tail.snapshotTimed().pendingContinuityBoundaries == 0,
                "resolve marked a pending split without a preview predecessor");
        CoreDecoder.Result later = f.frame(104, 1010, 5, true);
        check(later.counterOnlyBreak && f.flag(5) == PENDING,
                "real later numeric break lost its provisional marker");
    }

    private static void initialRejectedPreview() {
        Fixture f = new Fixture();
        check(!f.frame(99, 995, 5, false).accepted, "expected genuine CRC rejection");
        check(f.tail.snapshotTimed().confirmedGapBoundaries == 0,
                "initial rejected-only region has no accepted predecessor");
        for (int i = 0; i < 5; i++) {
            check(f.flag(i) == LiveTail.REJECTED_PREVIEW, "initial rejection became accepted or pending");
        }
        check(f.frame(100, 1000, 5, true).accepted && f.flag(5) == 0,
                "first accepted sample after leading rejects should remain a no-predecessor start");
        CoreDecoder.Result after = f.frame(101, 1005, 5, false);
        check(!after.accepted && f.frame(102, 1010, 5, true).breakBefore,
                "post-acceptance rejection lacks a true break");
        check(f.flag(15) == CONFIRMED && f.tail.snapshotTimed().confirmedGapBoundaries == 1,
                "genuine later CRC break lost its confirmed state");
    }

    private static void savedBoundaryBaselineCompatibility() {
        int[] values = {120, 130, 140};
        double previousSavedBaseline = 950;
        int[] continuity = {0, 0, 0};
        float[] noBreak = new DisplayPipeline(previousSavedBaseline).process(values, continuity, false);
        float[] reference = new DisplayPipeline(previousSavedBaseline).process(values, new int[]{1, 0, 0}, false);
        check(reference[0] == 0 && noBreak[0] != 0, "test must distinguish reset after saved pre-roll");
        // RecordingStore mask passed by History and original ZIP spans these three legacy flags.
        for (int flag : new int[]{1, 2, 8, 1 | 2 | 8, 8 | 16, 1 | (15 << 5)}) {
            float[] saved = new DisplayPipeline(previousSavedBaseline).process(values, new int[]{flag, 0, 0}, false);
            check(Arrays.equals(saved, reference), "saved legacy break bit failed to reset: " + flag);
        }
        int qualityMask = 15 << 5;
        int recovered = 4;
        int counterInterleave = 16;
        for (int flag : new int[]{PENDING, RETIRED, recovered, counterInterleave, 1 << 5, 1 << 6, 1 << 7, 1 << 8,
                qualityMask, counterInterleave | recovered | qualityMask}) {
            float[] projected = new DisplayPipeline(previousSavedBaseline).process(values, new int[]{flag, 0, 0}, false);
            check(Arrays.equals(projected, noBreak), "uncertainty or saved annotation reset baseline: " + flag);
        }
    }

    private static void candidateFlagContract() {
        check(LiveTail.CONTINUITY_PENDING == PENDING
                   && LiveTail.CONTINUITY_UNRESOLVED == RETIRED
                   && LiveTail.CONFIRMED_ECG_GAP == CONFIRMED,
                "flag contract differs from the frozen test interface");
        for (int flag : new int[]{PENDING, RETIRED}) {
            check(LiveTail.breaksDisplayedLine(flag) && !LiveTail.resetsDisplayFilter(flag),
                    "uncertainty must split the drawing and preserve baseline");
        }
        for (int flag : new int[]{CONFIRMED, LiveTail.REJECTED_PREVIEW}) {
            check(LiveTail.breaksDisplayedLine(flag) && LiveTail.resetsDisplayFilter(flag),
                    "actual interruption must split the drawing and reset baseline");
        }
        check(!LiveTail.breaksDisplayedLine(0) && !LiveTail.resetsDisplayFilter(0),
                "proved continuous sample should behave continuously");
    }

    public static void main(String[] args) throws Exception {
        check(args.length == 0, "unexpected standalone test arguments");
        run("preview flag contract", CurrentContinuityRegression::candidateFlagContract);
        run("first provisional point and first verified frame have no gap marker", CurrentContinuityRegression::firstPacketAndFirstAcceptedFrame);
        run("first resolve without a preview predecessor cannot create pending", CurrentContinuityRegression::firstResolveWithCounterOnlyBreak);
        run("initial rejected data hidden and true later CRC break preserved", CurrentContinuityRegression::initialRejectedPreview);
        run("saved boundary bits reset and saved quality/interleave bits preserve pre-roll", CurrentContinuityRegression::savedBoundaryBaselineCompatibility);
        run("counter-only boundary and exact position isolation", CurrentContinuityRegression::orderedProofAndIsolation);
        run("available CRC-valid proof before ECG trailer", CurrentContinuityRegression::evidenceBeforeTrailer);
        run("CRC rejection and hard split remain disconnected", CurrentContinuityRegression::corruptionAndTrueBreak);
        run("CRC-invalid, stale and duplicate ACC cannot change a boundary", CurrentContinuityRegression::invalidStaleAndDuplicateProof);
        run("whole-frame reordering, partial proof and 16-bit wrap", CurrentContinuityRegression::reorderedEvidenceAndWrap);
        run("reordered ACC fragments fail CRC", CurrentContinuityRegression::reorderedFragmentsFailCrc);
        run("23.00, 23.32, 26.82, 27.00, 29.00 and 29.50 second callback ages", CurrentContinuityRegression::historicalDelayRange);
        run("oldest still-retained and first evicted preview positions", CurrentContinuityRegression::exactRetentionBoundary);
        run("6,180 individual pending positions and oldest-slot proof", CurrentContinuityRegression::markCapacity);
        run("45-second proof for retained and then evicted cases", CurrentContinuityRegression::proofBeyondObservedDelay);
        run("recreation snapshots preserve and isolate live boundary state", CurrentContinuityRegression::snapshotRecreation);
        run("64-proof streaming capacity", CurrentContinuityRegression::evidenceCapacity);
        run("reconnect retires old marks and preserves a hard boundary", CurrentContinuityRegression::reconnectAndEpochIsolation);
        run("stop before proof and repeat-stop idempotence", CurrentContinuityRegression::stopBeforeProof);
        run("unresolved forever and fixed memory bound", CurrentContinuityRegression::unresolvedForever);
        run("stop after older proof preserves resolved geometry", CurrentContinuityRegression::stopAfterProof);
        run("raw immutability and display baseline boundary policy", CurrentContinuityRegression::displayBoundaries);
        System.out.printf("PASS current continuity cases=%d%n", completed);
    }
}

