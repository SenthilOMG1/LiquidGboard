package com.liquidglass.kb;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

/**
 * Where Shizuku announces itself, if the phone has it: it calls this with its binder whenever the keyboard's process starts.
 * The manifest lets only the system and the shell in. Nothing happens with it until real refraction is turned on.
 */
public final class LiveProvider extends ContentProvider {
    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!"sendBinder".equals(method) || extras == null) return null;
        try {
            extras.setClassLoader(LiveProvider.class.getClassLoader());
            Parcelable box = extras.getParcelable("moe.shizuku.privileged.api.intent.extra.BINDER");
            if (box == null) return null;
            Parcel p = Parcel.obtain();
            box.writeToParcel(p, 0);
            p.setDataPosition(0);
            IBinder shizuku = p.readStrongBinder();
            p.recycle();
            if (shizuku != null) LiveLink.shizuku(getContext(), shizuku);
        } catch (RuntimeException e) {
            L.e("live: shizuku binder", e);
        }
        return new Bundle();
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String a, String[] b) { return 0; }
    @Override public int update(Uri u, ContentValues v, String a, String[] b) { return 0; }
}
