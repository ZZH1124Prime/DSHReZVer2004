// JNI bootstrap ABI from iroh-android 2.0.0 (N0, MIT, see Iroh-MIT.txt).
// Compile this small declaration with javac for the pinned Android 35 D8.
package computer.iroh;
public final class IrohAndroid {
    static { System.loadLibrary("iroh_ffi"); }
    private IrohAndroid() {}
    public static native void installAndroidContext(android.content.Context context);
}
