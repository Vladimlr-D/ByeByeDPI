#include <arpa/inet.h>
#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>

#include "byedpi/error.h"
#include "main.h"

extern int server_fd;
static pthread_mutex_t proxy_mutex = PTHREAD_MUTEX_INITIALIZER;
static int proxy_started;
static int proxy_running;
static int proxy_listener_fd = -1;

int __real_listen(int fd, int backlog);
int __real_close(int fd);

int __wrap_listen(int fd, int backlog) {
    int result = __real_listen(fd, backlog);
    if (result == 0) {
        pthread_mutex_lock(&proxy_mutex);
        if (proxy_running) proxy_listener_fd = fd;
        pthread_mutex_unlock(&proxy_mutex);
    }
    return result;
}

int __wrap_close(int fd) {
    pthread_mutex_lock(&proxy_mutex);
    if (fd == proxy_listener_fd) proxy_listener_fd = -1;
    pthread_mutex_unlock(&proxy_mutex);
    return __real_close(fd);
}

int __wrap_daemon(__attribute__((unused)) int nochdir, __attribute__((unused)) int noclose) {
    LOG(LOG_S, "daemon mode is not supported in the native worker");
    errno = EPERM;
    return -1;
}

JNIEXPORT jint JNICALL
Java_io_github_romanvht_byedpi_core_ByeDpiProxy_jniStartProxy(JNIEnv *env, __attribute__((unused)) jobject thiz, jobjectArray args) {
    pthread_mutex_lock(&proxy_mutex);
    if (proxy_started) {
        pthread_mutex_unlock(&proxy_mutex);
        LOG(LOG_S, "proxy process already used");
        return -1;
    }
    proxy_started = 1;
    pthread_mutex_unlock(&proxy_mutex);

    int argc = (*env)->GetArrayLength(env, args);
    char **argv = calloc(argc + 1, sizeof(char *));
    int result = -1;
    if (!argv) {
        return result;
    }

    for (int i = 0; i < argc; i++) {
        jstring arg = (jstring) (*env)->GetObjectArrayElement(env, args, i);
        if (!arg) {
            goto cleanup;
        }

        const char *arg_str = (*env)->GetStringUTFChars(env, arg, NULL);
        if (arg_str) {
            argv[i] = strdup(arg_str);
            (*env)->ReleaseStringUTFChars(env, arg, arg_str);
        }
        (*env)->DeleteLocalRef(env, arg);
        if (!argv[i]) {
            goto cleanup;
        }
    }

    LOG(LOG_S, "starting proxy with %d args", argc);
    pthread_mutex_lock(&proxy_mutex);
    server_fd = -1;
    proxy_running = 1;
    pthread_mutex_unlock(&proxy_mutex);

    result = main(argc, argv);

    pthread_mutex_lock(&proxy_mutex);
    proxy_running = 0;
    proxy_listener_fd = -1;
    pthread_mutex_unlock(&proxy_mutex);
    LOG(LOG_S, "proxy return code %d", result);

cleanup:
    for (int i = 0; i < argc; i++) free(argv[i]);
    free(argv);
    return result;
}

JNIEXPORT jint JNICALL
Java_io_github_romanvht_byedpi_core_ByeDpiProxy_jniStopProxy(__attribute__((unused)) JNIEnv *env, __attribute__((unused)) jobject thiz) {
    LOG(LOG_S, "send shutdown to proxy");
    pthread_mutex_lock(&proxy_mutex);
    int result = proxy_listener_fd >= 0 ? shutdown(proxy_listener_fd, SHUT_RDWR) : -1;
    pthread_mutex_unlock(&proxy_mutex);
    return result;
}

static int listener_matches(const char *host, int port) {
    struct sockaddr_storage address;
    socklen_t address_size = sizeof(address);
    int accepting = 0;
    socklen_t accepting_size = sizeof(accepting);
    if (proxy_listener_fd < 0 ||
            getsockopt(proxy_listener_fd, SOL_SOCKET, SO_ACCEPTCONN, &accepting, &accepting_size) != 0 ||
            !accepting ||
            getsockname(proxy_listener_fd, (struct sockaddr *)&address, &address_size) != 0) {
        return 0;
    }
    if (address.ss_family == AF_INET) {
        const struct sockaddr_in *actual = (const struct sockaddr_in *)&address;
        struct in_addr expected;
        return ntohs(actual->sin_port) == port && inet_pton(AF_INET, host, &expected) == 1 &&
                actual->sin_addr.s_addr == expected.s_addr;
    }
    if (address.ss_family == AF_INET6) {
        const struct sockaddr_in6 *actual = (const struct sockaddr_in6 *)&address;
        struct in6_addr expected;
        return ntohs(actual->sin6_port) == port && inet_pton(AF_INET6, host, &expected) == 1 &&
                memcmp(&actual->sin6_addr, &expected, sizeof(expected)) == 0;
    }
    return 0;
}

JNIEXPORT jboolean JNICALL
Java_io_github_romanvht_byedpi_core_ByeDpiProxy_jniOwnsListener(
        JNIEnv *env, __attribute__((unused)) jobject thiz, jstring host, jint port) {
    const char *address = (*env)->GetStringUTFChars(env, host, NULL);
    if (!address) return JNI_FALSE;
    pthread_mutex_lock(&proxy_mutex);
    int matches = listener_matches(address, port);
    pthread_mutex_unlock(&proxy_mutex);
    (*env)->ReleaseStringUTFChars(env, host, address);
    return matches ? JNI_TRUE : JNI_FALSE;
}
