package com.liquidglass.kb;

import android.content.ComponentName;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * The few calls we need of Shizuku's protocol (version 13 on): say who we are, ask for permission, start {@link LiveServer}
 * with the shell's rights. Names and numbers are those of the official library, dev.rikka.shizuku 13.1.5 (MIT).
 * All calls block: never on the UI thread.
 */
final class Shizuku {
    private static final String SERVICE = "moe.shizuku.server.IShizukuService", APP = "moe.shizuku.server.IShizukuApplication",
            CONNECTION = "moe.shizuku.server.IShizukuServiceConnection";
    private static final int ADD_SERVICE = 12, REMOVE_SERVICE = 13, ASK = 15, ALLOWED = 16, ATTACH = 18;
    private static final int ANSWERED = 3, CONNECTED = 1, DIED = 2;

    interface Events {
        void answered(boolean yes);
        void connected(IBinder service);
        void died();
    }

    private final IBinder server;
    private final Events events;

    Shizuku(IBinder server, Events events) {
        this.server = server;
        this.events = events;
    }

    boolean alive() { return server.isBinderAlive(); }

    /** Shizuku announces itself more than once: still the same one? */
    boolean is(IBinder b) { return server == b; }

    private boolean known;

    /** Only once: Shizuku (13.6) fails with an exception when a process it knows already says so again. */
    synchronized void attach(Context c) throws RemoteException {
        if (known) return;
        Bundle b = new Bundle();
        b.putInt("shizuku:attach-api-version", 13);
        b.putString("shizuku:attach-package-name", c.getPackageName());
        call(ATTACH, app, b, null);
        known = true;
    }

    boolean allowed() throws RemoteException { return call(ALLOWED, null, null, null) != 0; }

    void ask() throws RemoteException { call(ASK, null, null, 1); }

    void start(Context c) throws Exception { call(ADD_SERVICE, connection, service(c), null); }

    void stop(Context c) throws Exception {
        Bundle b = service(c);
        b.putBoolean("shizuku:user-service-remove", true);
        call(REMOVE_SERVICE, connection, b, null);
    }

    private static Bundle service(Context c) throws Exception {
        Bundle b = new Bundle();
        b.putParcelable("shizuku:user-service-arg-component", new ComponentName(c.getPackageName(), LiveServer.class.getName()));
        b.putBoolean("shizuku:user-service-arg-debuggable", false);
        // another number after an update: Shizuku then replaces a helper that still runs the old code
        b.putInt("shizuku:user-service-arg-version-code", (int) (c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime / 1000));
        b.putBoolean("shizuku:user-service-arg-daemon", false);                // ends with the keyboard
        b.putBoolean("shizuku:user-service-arg-use-32-bit-app-process", false);
        b.putString("shizuku:user-service-arg-process-name", "glass");
        return b;
    }

    private int call(int code, IBinder who, Bundle args, Integer number) throws RemoteException {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(SERVICE);
            if (who != null) in.writeStrongBinder(who);
            if (args != null) { in.writeInt(1); args.writeToParcel(in, 0); }
            if (number != null) in.writeInt(number);
            if (!server.transact(code, in, out, 0)) throw new RemoteException("Shizuku is too old");
            out.readException();
            return out.dataAvail() >= 4 ? out.readInt() : 0;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    private final Binder app = new Binder() {
        { attachInterface(null, APP); }
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) return super.onTransact(code, in, out, flags);
            in.enforceInterface(APP);
            if (code == ANSWERED) {
                in.readInt();
                Bundle b = in.readInt() != 0 ? Bundle.CREATOR.createFromParcel(in) : null;
                events.answered(b != null && b.getBoolean("shizuku:request-permission-reply-allowed"));
            }
            return true;
        }
    };

    private final Binder connection = new Binder() {
        { attachInterface(null, CONNECTION); }
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) return super.onTransact(code, in, out, flags);
            in.enforceInterface(CONNECTION);
            if (code == CONNECTED) events.connected(in.readStrongBinder());
            else if (code == DIED) events.died();
            return true;
        }
    };
}
