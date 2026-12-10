package org.qardiocore.lab;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Process-local discovery leases. Owns no GATT and never enables Bluetooth. */
public final class SharedBleScanner {
    private static SharedBleScanner instance;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LinkedHashMap<Object,Subscription> subscriptions=new LinkedHashMap<>();
    private final Hub<ScanResult> hub;
    public static synchronized SharedBleScanner get(Context context){
        if(instance==null)instance=new SharedBleScanner(context.getApplicationContext());
        return instance;
    }
    private SharedBleScanner(Context context){
        hub=new Hub<>(new Hub.Driver<ScanResult>(){
            private BluetoothLeScanner scanner;
            private ScanCallback callback;
            public void start(final Hub.Sink<ScanResult> sink){
                BluetoothManager manager=(BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
                if(adapter==null||!adapter.isEnabled())throw new IllegalStateException("Bluetooth unavailable");
                scanner=adapter.getBluetoothLeScanner();
                if(scanner==null)throw new IllegalStateException("Scanner unavailable");
                callback=new ScanCallback(){
                    public void onScanResult(int type,ScanResult value){main.post(()->sink.result(value));}
                    public void onBatchScanResults(List<ScanResult> values){for(ScanResult value:values)main.post(()->sink.result(value));}
                    public void onScanFailed(int code){main.post(()->sink.failed(code));}
                };
                // Subscribers apply their own family filters; one route cannot narrow another's discovery.
                scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback);
            }
            public void stop(){
                BluetoothLeScanner previous=scanner;ScanCallback old=callback;scanner=null;callback=null;
                if(previous!=null&&old!=null)try{previous.stopScan(old);}catch(RuntimeException ignored){/* Generation invalidation still blocks stale callbacks. */}
            }
        });
    }
    private static void mainThread(){if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Discovery leases require main thread");}
    public Subscription subscribe(Object owner,int timeoutMs,ScanCallback callback){
        mainThread();if(owner==null||callback==null||timeoutMs<1||timeoutMs>30000)throw new IllegalArgumentException("Bounded owner, callback and timeout required");
        Subscription existing=subscriptions.get(owner);if(existing!=null&&existing.active())return existing;
        if(existing!=null)existing.close();
        if(subscriptions.size()>=32)throw new IllegalStateException("Discovery subscriber limit");
        Subscription subscription=new Subscription(owner);subscriptions.put(owner,subscription);
        subscription.lease=hub.open(owner,new Hub.Sink<ScanResult>(){
            public void result(ScanResult result){callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES,result);}
            public void failed(int code){subscription.close();callback.onScanFailed(code);}
        });
        if(subscription.active())main.postDelayed(subscription.expiry,timeoutMs);else subscription.close();
        return subscription;
    }
    public final class Subscription implements AutoCloseable {
        private final Object owner;private Hub<ScanResult>.Lease lease;private boolean closed;
        private final Runnable expiry=this::close;
        private Subscription(Object owner){this.owner=owner;}
        public boolean active(){return !closed&&lease!=null&&lease.active();}
        public void close(){mainThread();if(closed)return;closed=true;main.removeCallbacks(expiry);if(subscriptions.get(owner)==this)subscriptions.remove(owner);if(lease!=null)lease.close();}
    }

    /** Pure coordinator, single-thread confined by facade; extracted unchanged in host tests. */
    public static final class Hub<T> {
        public interface Sink<T>{void result(T value);void failed(int code);}
        public interface Driver<T>{void start(Sink<T> sink);void stop();}
        private final Driver<T> driver;
        private final LinkedHashMap<Object,Lease> owners=new LinkedHashMap<>();
        private long generation;private boolean running;
        public Hub(Driver<T> driver){this.driver=driver;}
        public final class Lease implements AutoCloseable {
            private final Object owner;private final Sink<T> sink;private boolean closed;
            private Lease(Object owner,Sink<T> sink){this.owner=owner;this.sink=sink;}
            public boolean active(){return !closed&&owners.get(owner)==this;}
            public void close(){if(!active())return;closed=true;owners.remove(owner);if(owners.isEmpty())stopPhysical();}
        }
        public Lease open(Object owner,Sink<T> sink){
            if(owner==null||sink==null)throw new IllegalArgumentException("Owner and sink required");
            Lease existing=owners.get(owner);if(existing!=null)return existing;
            if(owners.size()>=32)throw new IllegalStateException("Discovery subscriber limit");
            Lease lease=new Lease(owner,sink);owners.put(owner,lease);
            if(!running){running=true;final long epoch=++generation;
                try{driver.start(new Sink<T>(){
                    public void result(T value){if(!running||epoch!=generation)return;for(Lease l:new ArrayList<>(owners.values()))if(l.active())try{l.sink.result(value);}catch(RuntimeException ignored){/* One UI cannot cancel other owners. */}}
                    public void failed(int code){if(running&&epoch==generation)fail(code);}
                });}catch(RuntimeException unavailable){if(running&&epoch==generation)fail(-1);}
            }
            return lease;
        }
        private void stopPhysical(){generation++;boolean was=running;running=false;if(was)try{driver.stop();}catch(RuntimeException ignored){/* Ownership is already invalidated. */}}
        private void fail(int code){ArrayList<Lease> failed=new ArrayList<>(owners.values());owners.clear();for(Lease l:failed)l.closed=true;stopPhysical();for(Lease l:failed)try{l.sink.failed(code);}catch(RuntimeException ignored){/* Report remaining listeners too. */}}
        public int owners(){return owners.size();}
    }
}
