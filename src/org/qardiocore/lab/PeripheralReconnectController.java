package org.qardiocore.lab;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** One bounded address-targeted scan window; owns no GATT and cannot affect Core transport. */
public final class PeripheralReconnectController implements AutoCloseable {
    public interface Listener {
        void found(ScanResult result);
        /** 0 means bounded window expired without a match; -1 unavailable; -2 permission denied; positive is Android scan status. */
        void windowEnded(int scanErrorCode);
    }

    public static final int WINDOW_MS = 10_000;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object owner = new Object();
    private SharedBleScanner.Subscription subscription;
    private Runnable expiry;
    private String address;
    private Listener listener;
    private long scanEpoch;
    private boolean closed;

    public PeripheralReconnectController(Context context) {
        if (context == null) throw new IllegalArgumentException("Context required");
        this.context = context.getApplicationContext();
    }

    /** Must be called on the main thread. The lease is released on a match, failure or expiry. */
    public void scan(String selectedAddress, Listener callback) {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("Reconnect scanning requires main thread");
        if (closed) throw new IllegalStateException("Reconnect controller is closed");
        if (!BluetoothAdapterCompat.isAddress(selectedAddress) || callback == null) throw new IllegalArgumentException("Selected address and listener required");
        closeWindow();
        final long epoch = ++scanEpoch;
        address = selectedAddress;
        listener = callback;
        try {
            SharedBleScanner.Subscription created = SharedBleScanner.get(context).subscribe(owner, WINDOW_MS, new ScanCallback() {
                @Override public void onScanResult(int callbackType, ScanResult result) { matched(epoch, result); }
                @Override public void onBatchScanResults(java.util.List<ScanResult> results) { for (ScanResult result : results) matched(epoch, result); }
                @Override public void onScanFailed(int errorCode) { ended(epoch, errorCode); }
            });
            if (epoch != scanEpoch || listener == null) { created.close(); return; }
            subscription = created;
            expiry = () -> ended(epoch, 0);
            main.postDelayed(expiry, WINDOW_MS);
            if (!created.active()) ended(epoch, -1);
        } catch (SecurityException denied) {
            ended(epoch, -2);
        } catch (RuntimeException unavailable) {
            ended(epoch, -1);
        }
    }

    private void matched(long epoch, ScanResult result) {
        if (closed || epoch != scanEpoch || listener == null || result == null) return;
        try {
            BluetoothDevice device = result.getDevice();
            if (device == null || !address.equalsIgnoreCase(device.getAddress())) return;
            Listener callback = listener;
            finishWindow(epoch);
            callback.found(result);
        } catch (SecurityException denied) { ended(epoch, -2); }
    }

    private void ended(long epoch, int errorCode) {
        if (closed || epoch != scanEpoch || listener == null) return;
        Listener callback = listener;
        finishWindow(epoch);
        callback.windowEnded(errorCode);
    }

    private void finishWindow(long epoch) {
        if (epoch != scanEpoch) return;
        scanEpoch++;
        if (expiry != null) { main.removeCallbacks(expiry); expiry = null; }
        SharedBleScanner.Subscription old = subscription;
        subscription = null;
        listener = null;
        if (old != null) old.close();
    }

    private void closeWindow() {
        if (expiry != null) { main.removeCallbacks(expiry); expiry = null; }
        SharedBleScanner.Subscription old = subscription;
        subscription = null;
        listener = null;
        scanEpoch++;
        if (old != null) old.close();
    }

    public void cancelScan() { if (Looper.myLooper() == Looper.getMainLooper()) closeWindow(); else main.post(this::cancelScan); }
    public boolean scanning() { return !closed && subscription != null && subscription.active(); }

    @Override public void close() {
        if (Looper.myLooper() == Looper.getMainLooper()) closeOnMain();
        else main.post(this::closeOnMain);
    }

    private void closeOnMain() { if (closed) return; closeWindow(); closed = true; }

    /** Keep identity filtering independent of family names and manufacturer data. */
    private static final class BluetoothAdapterCompat {
        static boolean isAddress(String value) { return value != null && value.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}"); }
    }
}