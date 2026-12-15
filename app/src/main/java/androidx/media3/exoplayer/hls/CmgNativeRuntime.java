package androidx.media3.exoplayer.hls;

import androidx.annotation.Nullable;

/** JNI names are part of the CMG runtime ABI. */
public final class CmgNativeRuntime {
    private static boolean loadAttempted;
    private static boolean available;

    private CmgNativeRuntime() {
    }

    public static synchronized boolean isAvailable() {
        if (!loadAttempted) {
            loadAttempted = true;
            try {
                System.loadLibrary("cmg_decrypt");
                available = nativeApiVersion() == 2;
            } catch (LinkageError | SecurityException ignored) {
                available = false;
            }
        }
        return available;
    }

    public static native int nativeApiVersion();
    public static native void configureLocation(String location);
    public static native boolean configure(String value);
    public static native boolean initialize();
    public static native void setClock(long clock);
    public static native void reset();
    public static native void setPlayerTag(String tag);
    public static native boolean updateSession();
    @Nullable
    public static native byte[] decodeStateNal(byte[] nal);
    public static native int decodeVideoNalInPlace(byte[] nal, int offset, int length);
}
