// Mesa before 26.0.2 can pick SHM for X11 software presentation even when
// the X server is in a different IPC namespace and cannot attach the segment.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <sys/shm.h>
#include <xcb/shm.h>

static bool from_mesa_egl(void *caller)
{
    Dl_info info;
    if (!dladdr(caller, &info) || !info.dli_fname)
        return false;

    const char *slash = strrchr(info.dli_fname, '/');
    const char *file = slash ? slash + 1 : info.dli_fname;
    static const char library[] = "libEGL_mesa.so";
    return strncmp(file, library, sizeof(library) - 1) == 0 &&
           (file[sizeof(library) - 1] == '\0' || file[sizeof(library) - 1] == '.');
}

static bool x11_accepts_shared_memory(xcb_connection_t *connection)
{
    int segment = shmget(IPC_PRIVATE, 4096, IPC_CREAT | 0600);
    if (segment == -1)
        return false;

    xcb_shm_seg_t id = xcb_generate_id(connection);
    if (id == (xcb_shm_seg_t)-1) {
        shmctl(segment, IPC_RMID, NULL);
        return false;
    }
    xcb_generic_error_t *error = xcb_request_check(
        connection, xcb_shm_attach_checked(connection, id, segment, 0));
    bool attached = !error && !xcb_connection_has_error(connection);
    free(error);
    shmctl(segment, IPC_RMID, NULL);

    if (attached) {
        error = xcb_request_check(connection, xcb_shm_detach_checked(connection, id));
        free(error);
    }
    return attached;
}

xcb_query_extension_cookie_t xcb_query_extension(xcb_connection_t *connection,
                                                  uint16_t length, const char *name)
{
    typedef xcb_query_extension_cookie_t (*QueryExtension)(xcb_connection_t *, uint16_t, const char *);
    QueryExtension query = (QueryExtension)dlsym(RTLD_NEXT, "xcb_query_extension");
    if (!query)
        return (xcb_query_extension_cookie_t){0};

    static const char shm[] = "MIT-SHM";
    if (length == sizeof(shm) - 1 && memcmp(name, shm, length) == 0 &&
        from_mesa_egl(__builtin_extract_return_addr(__builtin_return_address(0)))) {
        const xcb_query_extension_reply_t *extension = xcb_get_extension_data(connection, &xcb_shm_id);
        if (extension && extension->present && !x11_accepts_shared_memory(connection)) {
            // Give Mesa a regular absent-extension reply. Its own fallback then
            // uploads the rendered pixels over the X connection using PutImage.
            return query(connection, 0, "");
        }
    }
    return query(connection, length, name);
}
