from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "src" / "org" / "qardiocore" / "lab"

def require(condition, message):
    if not condition:
        raise SystemExit("FAIL: " + message)

def method_body(source, signature):
    start = source.find(signature)
    require(start >= 0, "missing method: " + signature)
    opening = source.find("{", start)
    require(opening >= 0, "missing method body: " + signature)
    depth = 0
    for i in range(opening, len(source)):
        if source[i] == "{":
            depth += 1
        elif source[i] == "}":
            depth -= 1
            if depth == 0:
                return source[opening + 1:i]
    raise SystemExit("FAIL: unterminated method: " + signature)

ble = (SRC / "BleClient.java").read_text(encoding="utf-8")
service = (SRC / "RecordingService.java").read_text(encoding="utf-8")
protocol = (SRC / "Protocol.java").read_text(encoding="utf-8")
policy = (SRC / "RecordingPolicy.java").read_text(encoding="utf-8")

input_uuid = "14d93de6-5af8-4fd4-adde-02e8954106d2"
require(input_uuid in protocol and "INPUT=id(" + chr(34) + input_uuid in protocol,
        "reported timeout UUID must remain the required Core INPUT/control/contact characteristic")
require("k.equals(" + chr(34) + "subscribe" + chr(34) + ")&&c!=null&&c.equals(Protocol.ECG)" in ble,
        "only ECG is separately classified; INPUT must remain required session control")
require('timeout(op.isOptional()?5000:12000' in ble
        and 'fatal("GATT timeout "+op.kind+" "+op.characteristic+"; close prevents stale callback reuse")' in ble,
        "required subscription timeout must close the failed GATT rather than overlap a pending operation")
close_body = method_body(ble, "private void close(String reason)")
require("closed=true" in close_body and "queue.clear()" in close_body
        and "current=null" in close_body and "gatt.close()" in close_body,
        "closing a timed-out GATT must invalidate its queued/current operations")
require('later(()->{if(live(g))complete("subscribe",d.getCharacteristic().getUuid(),status);})' in ble,
        "late descriptor callbacks must not complete an operation after GATT close")

retry_body = method_body(service, "private static boolean requiresUserAction(String reason)")
fatal_tokens = re.findall(r'value\.contains\("([^"]+)"\)', retry_body)
reported_error = "GATT timeout subscribe " + input_uuid
require(fatal_tokens, "user-action classifier should expose an explicit fatal-token allowlist")
require(not any(token in reported_error.lower() for token in fatal_tokens),
        "the exact INPUT timeout must stay retryable, not terminal")
require("boolean fatal=requiresUserAction(lastBleState);" in service
        and "if(!fatal&&policy.lost(SystemClock.elapsedRealtime()))" in service
        and "deferUntilSave(sessionId,serial" in service
        and 'status="RECONNECTING"' in service,
        "requested session close path must defer recovery until save and enter reconnect")
require("if(!suspended&&policy.due(now)&&ble==null){policy.attempting();attempt();}" in service,
        "bounded retry tick must create a fresh client after the failed client closes")
require("if(policy.requested&&!autoStarting){autoStarting=true;main.post(()->{if(token==generation&&ble!=null&&!finishing)ble.startCapture();});}" in service,
        "successful reconnect must reinitialize capture in the same requested session")

retry = method_body(policy, "public void schedule(long now)")
require("nextAttempt=now+RETRY_DELAYS_MS[Math.min(attempts,RETRY_DELAYS_MS.length-1)]" in retry,
        "retry schedule must retain its capped backoff")
require("MAX_RETRY_INTERVAL_MS=120_000L" in policy,
        "retry interval must retain its two-minute ceiling")

java_test = """package org.qardiocore.lab;
public final class TimeoutRetryPolicyTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        RecordingPolicy policy = new RecordingPolicy();
        policy.begin();
        policy.connected();
        policy.start();
        long now = 1000L;
        check(policy.lost(now), "requested recording must enter reconnect");
        long[] intervals = {5000L, 15000L, 30000L, 60000L, 120000L, 120000L, 120000L};
        for (int attempt = 0; attempt < intervals.length; attempt++) {
            long due = policy.nextAttempt;
            check(due - now == intervals[attempt], "backoff mismatch at attempt " + attempt);
            check(policy.due(due), "retry must remain due");
            policy.attempting();
            final boolean[] released = {false, false};
            ReconnectAttemptFailure.Outcome outcome = ReconnectAttemptFailure.handle(
                policy, due + 1L, false,
                () -> released[0] = true, () -> released[1] = true);
            check(outcome == ReconnectAttemptFailure.Outcome.RETRY_SCHEDULED,
                "transient timeout must not make requested recording terminal");
            check(released[0] && released[1], "failed GATT must be detached and closed");
            check(policy.reconnecting && policy.requested && !policy.terminal,
                "same logical recording must remain retryable");
            now = due + 1L;
        }
        check(policy.nextAttempt - now <= RecordingPolicy.MAX_RETRY_INTERVAL_MS,
            "backoff must remain within the configured maximum");
        System.out.println("TimeoutRetryPolicyTest PASS attempts=" + intervals.length);
    }
}
"""

java_home = os.environ.get("JAVA_HOME")
if java_home:
    java_bin = Path(java_home) / "bin"
    javac, java = java_bin / "javac", java_bin / "java"
else:
    javac = Path(shutil.which("javac") or "")
    java = Path(shutil.which("java") or "")
if not javac.is_file() or not java.is_file():
    raise SystemExit("FAIL: set JAVA_HOME or provide javac/java on PATH")

with tempfile.TemporaryDirectory(prefix="core-timeout-retry-") as temp:
    harness = Path(temp) / "TimeoutRetryPolicyTest.java"
    harness.write_text(java_test, encoding="utf-8")
    subprocess.run([
        str(javac), "--release", "8", "-d", temp,
        str(SRC / "RecordingPolicy.java"),
        str(SRC / "ReconnectAttemptFailure.java"),
        str(harness),
    ], check=True)
    subprocess.run([
        str(java), "-cp", temp, "org.qardiocore.lab.TimeoutRetryPolicyTest"
    ], check=True)

print("CoreTimeoutRetryContractTest PASS exact_uuid=INPUT same_session=retryable max_backoff_ms=120000")
