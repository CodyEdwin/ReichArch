/*
 * reichpty — minimal forkpty() bridge for ReichArch.
 *
 * Creates a pseudo-terminal, forks, and execs the device's `su -c ...`
 * inside it so the root shell sees a real controlling terminal
 * (job control, ncurses, window resizing, ...).
 */

#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static char **to_array(JNIEnv *env, jobjectArray array) {
    jsize n = (*env)->GetArrayLength(env, array);
    char **out = (char **) calloc((size_t) n + 1, sizeof(char *));
    if (out == NULL) {
        return NULL;
    }
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, array, i);
        const char *utf = (*env)->GetStringUTFChars(env, s, NULL);
        out[i] = utf != NULL ? strdup(utf) : NULL;
        if (utf != NULL) {
            (*env)->ReleaseStringUTFChars(env, s, utf);
        }
        (*env)->DeleteLocalRef(env, s);
    }
    out[n] = NULL;
    return out;
}

static void free_array(char **a) {
    if (a == NULL) {
        return;
    }
    for (char **p = a; *p != NULL; p++) {
        free(*p);
    }
    free(a);
}

JNIEXPORT jintArray JNICALL
Java_com_reicharch_app_Pty_fork(JNIEnv *env, jclass cls,
                                jobjectArray argv, jobjectArray envv,
                                jstring cwd, jint cols, jint rows) {
    (void) cls;

    char **args = to_array(env, argv);
    char **envp = to_array(env, envv);
    if (args == NULL || args[0] == NULL) {
        free_array(args);
        free_array(envp);
        return NULL;
    }

    const char *dir = "/";
    if (cwd != NULL) {
        dir = (*env)->GetStringUTFChars(env, cwd, NULL);
    }

    int master = posix_openpt(O_RDWR | O_NOCTTY);
    if (master < 0) {
        goto fail;
    }
    if (grantpt(master) != 0 || unlockpt(master) != 0) {
        close(master);
        goto fail;
    }

    char *slave_name = ptsname(master);
    if (slave_name == NULL) {
        close(master);
        goto fail;
    }

    int slave = open(slave_name, O_RDWR | O_NOCTTY);
    if (slave < 0) {
        close(master);
        goto fail;
    }

    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_col = (unsigned short) (cols > 0 ? cols : 80);
    ws.ws_row = (unsigned short) (rows > 0 ? rows : 24);
    ioctl(master, TIOCSWINSZ, &ws);

    pid_t pid = fork();
    if (pid < 0) {
        close(slave);
        close(master);
        goto fail;
    }

    if (pid == 0) {
        setsid();
        ioctl(slave, TIOCSCTTY, 0);
        dup2(slave, STDIN_FILENO);
        dup2(slave, STDOUT_FILENO);
        dup2(slave, STDERR_FILENO);
        if (slave > STDERR_FILENO) {
            close(slave);
        }
        close(master);
        if (dir != NULL) {
            chdir(dir);
        }
        if (strchr(args[0], '/') != NULL) {
            execve(args[0], args, envp);
        } else {
            static const char *dirs[] = {"/system/bin/", "/system/xbin/", "/sbin/", NULL};
            char path[256];
            for (int i = 0; dirs[i] != NULL; i++) {
                snprintf(path, sizeof(path), "%s%s", dirs[i], args[0]);
                execve(path, args, envp);
            }
            execvp(args[0], args);
        }
        _exit(127);
    }

    close(slave);

    jintArray result = (*env)->NewIntArray(env, 2);
    if (result != NULL) {
        jint values[2];
        values[0] = master;
        values[1] = (jint) pid;
        (*env)->SetIntArrayRegion(env, result, 0, 2, values);
    } else {
        close(master);
    }

    if (cwd != NULL && dir != NULL) {
        (*env)->ReleaseStringUTFChars(env, cwd, dir);
    }
    free_array(args);
    free_array(envp);
    return result;

fail:
    if (cwd != NULL && dir != NULL) {
        (*env)->ReleaseStringUTFChars(env, cwd, dir);
    }
    free_array(args);
    free_array(envp);
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_reicharch_app_Pty_read(JNIEnv *env, jclass cls,
                                jint fd, jbyteArray buffer, jint off, jint len,
                                jint timeoutMs) {
    (void) cls;
    struct pollfd pfd;
    pfd.fd = (int) fd;
    pfd.events = POLLIN;
    pfd.revents = 0;

    int ready;
    do {
        ready = poll(&pfd, 1, (int) timeoutMs);
    } while (ready < 0 && errno == EINTR);

    if (ready == 0) {
        return -2; /* timeout, caller keeps looping */
    }
    if (ready < 0) {
        return -1;
    }

    jbyte *bytes = (*env)->GetByteArrayElements(env, buffer, NULL);
    if (bytes == NULL) {
        return -1;
    }
    ssize_t n;
    do {
        n = read((int) fd, bytes + off, (size_t) len);
    } while (n < 0 && errno == EINTR);
    (*env)->ReleaseByteArrayElements(env, buffer, bytes, 0);
    return (jint) n;
}

JNIEXPORT jboolean JNICALL
Java_com_reicharch_app_Pty_alive(JNIEnv *env, jclass cls, jint pid) {
    (void) env;
    (void) cls;
    if (pid <= 0) {
        return JNI_FALSE;
    }
    if (kill((pid_t) pid, 0) == 0) {
        return JNI_TRUE;
    }
    return errno == EPERM ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_reicharch_app_Pty_write(JNIEnv *env, jclass cls,
                                 jint fd, jbyteArray buffer, jint off, jint len) {
    (void) cls;
    jbyte *bytes = (*env)->GetByteArrayElements(env, buffer, NULL);
    if (bytes == NULL) {
        return -1;
    }
    jint written = 0;
    while (written < len) {
        ssize_t n = write((int) fd, bytes + off + written, (size_t) (len - written));
        if (n < 0) {
            if (errno == EINTR) {
                continue;
            }
            break;
        }
        written += (jint) n;
    }
    (*env)->ReleaseByteArrayElements(env, buffer, bytes, JNI_ABORT);
    return written;
}

JNIEXPORT void JNICALL
Java_com_reicharch_app_Pty_resize(JNIEnv *env, jclass cls,
                                  jint fd, jint cols, jint rows) {
    (void) env;
    (void) cls;
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_col = (unsigned short) (cols > 0 ? cols : 80);
    ws.ws_row = (unsigned short) (rows > 0 ? rows : 24);
    ioctl((int) fd, TIOCSWINSZ, &ws);
}

JNIEXPORT jint JNICALL
Java_com_reicharch_app_Pty_waitFor(JNIEnv *env, jclass cls, jint pid, jint timeoutMs) {
    (void) env;
    (void) cls;

    int status = 0;
    long waited = 0;

    for (;;) {
        pid_t r = waitpid((pid_t) pid, &status, WNOHANG);
        if (r == (pid_t) pid) {
            if (WIFEXITED(status)) {
                return WEXITSTATUS(status);
            }
            if (WIFSIGNALED(status)) {
                return 128 + WTERMSIG(status);
            }
            return 0;
        }
        if (r < 0 && errno != EINTR) {
            return 0;
        }
        if (timeoutMs > 0 && waited >= timeoutMs) {
            kill(-(pid_t) pid, SIGKILL);
            kill((pid_t) pid, SIGKILL);
            if (waitpid((pid_t) pid, &status, 0) == (pid_t) pid) {
                return WIFSIGNALED(status) ? 128 + WTERMSIG(status) : 0;
            }
            return -1;
        }
        usleep(50 * 1000);
        waited += 50;
    }
}

JNIEXPORT void JNICALL
Java_com_reicharch_app_Pty_hangup(JNIEnv *env, jclass cls, jint fd) {
    (void) env;
    (void) cls;
    pid_t fg = tcgetpgrp((int) fd);
    if (fg > 0) {
        kill(-fg, SIGHUP);
        kill(fg, SIGHUP);
    }
}

JNIEXPORT void JNICALL
Java_com_reicharch_app_Pty_kill9(JNIEnv *env, jclass cls, jint pid) {
    (void) env;
    (void) cls;
    kill(-(pid_t) pid, SIGKILL);
    kill((pid_t) pid, SIGKILL);
}

JNIEXPORT void JNICALL
Java_com_reicharch_app_Pty_kill(JNIEnv *env, jclass cls, jint pid) {
    (void) env;
    (void) cls;
    kill(-(pid_t) pid, SIGHUP);
    kill((pid_t) pid, SIGHUP);
}

JNIEXPORT void JNICALL
Java_com_reicharch_app_Pty_close(JNIEnv *env, jclass cls, jint fd) {
    (void) env;
    (void) cls;
    close((int) fd);
}
