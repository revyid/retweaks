package moe.shizuku.manager.adb;

public final class PairingContext {
    static {
        System.loadLibrary("adb");
    }

    private final long nativePtr;
    public final byte[] msg;

    private PairingContext(long ptr) {
        this.nativePtr = ptr;
        this.msg = nativeMsg(ptr);
    }

    public static PairingContext create(byte[] passwordPlusExportedKey) {
        long ptr = nativeConstructor(true, passwordPlusExportedKey);
        return ptr != 0 ? new PairingContext(ptr) : null;
    }

    public boolean initCipher(byte[] theirMsg) {
        return nativeInitCipher(nativePtr, theirMsg);
    }

    public byte[] encrypt(byte[] plain) {
        return nativeEncrypt(nativePtr, plain);
    }

    public byte[] decrypt(byte[] cipher) {
        return nativeDecrypt(nativePtr, cipher);
    }

    public void destroy() {
        nativeDestroy(nativePtr);
    }

    private static native long nativeConstructor(boolean isClient, byte[] password);
    private native byte[] nativeMsg(long ptr);
    private native boolean nativeInitCipher(long ptr, byte[] theirMsg);
    private native byte[] nativeEncrypt(long ptr, byte[] data);
    private native byte[] nativeDecrypt(long ptr, byte[] data);
    private native void nativeDestroy(long ptr);
}
