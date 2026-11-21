#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ipc.h>
#include <sys/shm.h>
#include <xcb/shm.h>
#include <xcb/xcb.h>

int main(int argc, char **argv) {
    if (argc != 2 || (strcmp(argv[1], "attach") != 0 && strcmp(argv[1], "reject") != 0)) {
        fprintf(stderr, "Usage: %s attach|reject\n", argv[0]);
        return 2;
    }
    const bool expect_attach = strcmp(argv[1], "attach") == 0;
    xcb_connection_t *connection = xcb_connect(NULL, NULL);
    if (xcb_connection_has_error(connection)) {
        fprintf(stderr, "Could not connect to the Xvfb display.\n");
        xcb_disconnect(connection);
        return 1;
    }
    const xcb_query_extension_reply_t *extension = xcb_get_extension_data(connection, &xcb_shm_id);
    if (!extension || !extension->present) {
        fprintf(stderr, "Xvfb must advertise MIT-SHM in both test cases.\n");
        xcb_disconnect(connection);
        return 1;
    }

    const int shmid = shmget(IPC_PRIVATE, 4096, IPC_CREAT | 0600);
    if (shmid < 0) {
        perror("shmget");
        xcb_disconnect(connection);
        return 1;
    }
    const xcb_shm_seg_t segment = xcb_generate_id(connection);
    xcb_generic_error_t *error = xcb_request_check(connection,
        xcb_shm_attach_checked(connection, segment, shmid, 0));
    const bool attached = error == NULL;
    if (attached) {
        error = xcb_request_check(connection, xcb_shm_detach_checked(connection, segment));
        if (error) fprintf(stderr, "MIT-SHM detach failed with X11 error %u.\n", (unsigned int)error->error_code);
    } else {
        printf("Xvfb rejected SysV MIT-SHM with X11 error %u.\n", (unsigned int)error->error_code);
    }
    const bool detached = (!attached || error == NULL) && !xcb_connection_has_error(connection);
    free(error);
    xcb_disconnect(connection);
    if (shmctl(shmid, IPC_RMID, NULL) < 0) {
        perror("shmctl");
        return 1;
    }
    if (attached != expect_attach) {
        fprintf(stderr, "The X11 server did not exhibit the expected MIT-SHM behavior (%s).\n", argv[1]);
        return 1;
    }
    if (attached && detached) puts("Xvfb accepted SysV MIT-SHM.");
    return detached ? 0 : 1;
}
