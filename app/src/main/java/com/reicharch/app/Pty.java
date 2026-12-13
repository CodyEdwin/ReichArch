package com.reicharch.app;

/** Thin JNI wrapper around a forkpty() session. */
final class Pty {

    static {
        System.loadLibrary("reichpty");
    }

    private Pty() {
    }

    /** @return {masterFd, pid} */
    static native int[] fork(String[] argv, String[] envp, String cwd, int cols, int rows);

    static native int read(int fd, byte[] buf, int off, int len, int timeoutMs);

    static native int write(int fd, byte[] buf, int off, int len);

    static native boolean alive(int pid);

    static native void resize(int fd, int cols, int rows);

    /** Waits up to timeoutMs, then SIGKILLs the session. Returns exit status. */
    static native int waitFor(int pid, int timeoutMs);

    /** SIGHUPs the terminal's foreground process group (the shell). */
    static native void hangup(int fd);

    static native void kill(int pid);

    /** SIGKILL to the session and its process group. */
    static native void kill9(int pid);

    static native void close(int fd);
}
