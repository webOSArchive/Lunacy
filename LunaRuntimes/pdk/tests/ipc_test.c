/* Host test of libpreload/ipc.h: System V and POSIX shared memory and named semaphores as files
   in a webOS root, shared with a forked child as on webOS. */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <limits.h>
#include <sys/wait.h>

static char test_root[PATH_MAX];
static const char *webos_root(size_t *len) { if (len) *len = strlen(test_root); return test_root; }
#include "ipc.h"

static int failures;
#define CHECK(cond, what) do { if (!(cond)) { fprintf(stderr, "ipc_test: FAIL %s (errno %d)\n", what, errno); failures++; } } while (0)

int main(void)
{
	snprintf(test_root, sizeof test_root, "%s/lunacy-ipc-test-%d", getenv("TMPDIR") ? getenv("TMPDIR") : "/tmp", getpid());
	mkdir(test_root, 0700);

	/* A keyed segment: made, found again, refused with IPC_EXCL, attached in a child. */
	int id = shmget(0x1234, 4096, IPC_CREAT | 0600);
	CHECK(id > 0, "shmget creates");
	CHECK(shmget(0x1234, 4096, 0) == id, "shmget finds the key");
	CHECK(shmget(0x1234, 4096, IPC_CREAT | IPC_EXCL | 0600) < 0 && errno == EEXIST, "IPC_EXCL refuses");
	CHECK(shmget(0x1234, 8192, 0) < 0 && errno == EINVAL, "a bigger size is refused");
	CHECK(shmget(0x9999, 4096, 0) < 0 && errno == ENOENT, "an unknown key is ENOENT");
	char *p = shmat(id, NULL, 0);
	CHECK(p != (void *)-1, "shmat");
	pid_t child = fork();
	if (child == 0) {
		char *q = shmat(id, NULL, 0);
		if (q == (void *)-1) _exit(2);
		strcpy(q, "from the child");
		shmdt(q);
		_exit(0);
	}
	int st; waitpid(child, &st, 0);
	CHECK(WIFEXITED(st) && WEXITSTATUS(st) == 0, "the child attaches");
	CHECK(strcmp(p, "from the child") == 0, "the child's write is seen");
	struct shmid_ds ds;
	CHECK(shmctl(id, IPC_STAT, &ds) == 0 && ds.shm_segsz == 4096, "IPC_STAT's size");
	CHECK(shmctl(id, IPC_RMID, NULL) == 0, "IPC_RMID");
	CHECK(strcmp(p, "from the child") == 0, "an attached segment outlives IPC_RMID");
	CHECK(shmdt(p) == 0, "shmdt");
	CHECK(shmget(0x1234, 4096, 0) < 0 && errno == ENOENT, "the key is free after IPC_RMID");
	int id2 = shmget(0x1234, 4096, IPC_CREAT | 0600);
	CHECK(id2 > 0 && id2 != id, "the key makes a new segment");
	shmctl(id2, IPC_RMID, NULL);

	/* A private segment, two of them distinct. */
	int a = shmget(IPC_PRIVATE, 100, IPC_CREAT | 0600), b = shmget(IPC_PRIVATE, 100, IPC_CREAT | 0600);
	CHECK(a > 0 && b > 0 && a != b, "IPC_PRIVATE segments are distinct");
	shmctl(a, IPC_RMID, NULL); shmctl(b, IPC_RMID, NULL);

	/* POSIX shared memory. */
	int fd = shm_open("/lunacy-test", O_RDWR | O_CREAT, 0600);
	CHECK(fd >= 0, "shm_open creates");
	if (fd >= 0) close(fd);
	CHECK(shm_open("/lunacy-test", O_RDWR | O_CREAT | O_EXCL, 0600) < 0 && errno == EEXIST, "shm_open O_EXCL");
	CHECK(shm_open("/a/b", O_RDWR | O_CREAT, 0600) < 0 && errno == EINVAL, "a name with a slash is refused");
	CHECK(shm_unlink("/lunacy-test") == 0, "shm_unlink");

	/* A named semaphore, shared with a child. */
	sem_t *s = sem_open("/lunacy-sem", O_CREAT, 0600, 0);
	CHECK(s != SEM_FAILED, "sem_open creates");
	CHECK(sem_open("/lunacy-sem", O_CREAT | O_EXCL, 0600, 0) == SEM_FAILED && errno == EEXIST, "sem_open O_EXCL");
	child = fork();
	if (child == 0) {
		sem_t *c = sem_open("/lunacy-sem", 0);
		if (c == SEM_FAILED) _exit(2);
		sem_post(c);
		_exit(0);
	}
	waitpid(child, &st, 0);
	CHECK(WIFEXITED(st) && WEXITSTATUS(st) == 0, "the child opens the semaphore");
	struct timespec until; clock_gettime(CLOCK_REALTIME, &until); until.tv_sec += 2;
	CHECK(sem_timedwait(s, &until) == 0, "the child's post is seen");
	CHECK(sem_close(s) == 0, "sem_close");
	CHECK(sem_unlink("/lunacy-sem") == 0, "sem_unlink");
	CHECK(sem_open("/lunacy-sem", 0) == SEM_FAILED && errno == ENOENT, "an unlinked semaphore is gone");

	char cmd[PATH_MAX + 16]; snprintf(cmd, sizeof cmd, "rm -rf '%s'", test_root); if (system(cmd)) {}
	if (failures) { fprintf(stderr, "ipc_test: %d failed\n", failures); return 1; }
	printf("ipc_test: ok\n");
	return 0;
}
