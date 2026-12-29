// This one class has to carry this name: Shizuku packs its binder in it. (The file lies here because every build compiles this folder.)
package moe.shizuku.api;

import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

final class BinderContainer implements Parcelable {
    final IBinder binder;

    private BinderContainer(IBinder binder) { this.binder = binder; }

    @Override public int describeContents() { return 0; }

    @Override public void writeToParcel(Parcel out, int flags) { out.writeStrongBinder(binder); }

    public static final Creator<BinderContainer> CREATOR = new Creator<BinderContainer>() {
        @Override public BinderContainer createFromParcel(Parcel in) { return new BinderContainer(in.readStrongBinder()); }
        @Override public BinderContainer[] newArray(int n) { return new BinderContainer[n]; }
    };
}
