/*
 * System V shared memory and POSIX's shared memory and named semaphores for the PDK preload
 * (Docs/pdk.md, "6n"), as files in the webOS root. Included by preload.c, which gives it
 * webos_root(); a header of its own so the host tests (tests/ipc_test.c) can run it.
 */
#ifndef LUNACY_IPC_H
#define LUNACY_IPC_H
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <sys/ipc.h>
#include <sys/mman.h>
#include <sys/stat.h>

/* ---- shared memory and named semaphores (Docs/pdk.md, "6n") ----
 *
 * webOS had System V shared memory and a /dev/shm for POSIX's; Android has neither: its kernel
 * leaves System V IPC out and its app seccomp policy refuses the calls, and there is no
 * /dev/shm. Classic's Palm OS engine (2026-12-20) uses both, in a process its launcher forks.
 * So these are files: System V
 * segments in the webOS root's /tmp/.lunacy-shm ("id-<id>", and "key-<key>" a link to the
 * segment a key names), POSIX objects in the root's /dev/shm, as glibc names them there. They
 * are mapped shared, so a process and its children see one segment, as on webOS.
 *
 * One difference: a segment removed with IPC_RMID can't be attached again by its id, which
 * Linux allowed until the last process detached (POSIX leaves it undefined).
 */
#include <sys/shm.h>
#include <semaphore.h>

static int ipc_dir(const char *sub, char *out)
{
	size_t root_len;
	const char *root = webos_root(&root_len);
	char at[PATH_MAX];
	if (!root) { errno = ENOSYS; return -1; }
	snprintf(at, sizeof at, "%s", root);
	for (const char *p = sub; *p; ) {
		const char *end = strchr(p, '/');
		size_t n = end ? (size_t)(end - p) : strlen(p);
		size_t l = strlen(at);
		if (l + n + 2 > sizeof at) { errno = ENAMETOOLONG; return -1; }
		at[l] = '/'; memcpy(at + l + 1, p, n); at[l + 1 + n] = 0;
		if (mkdirat(AT_FDCWD, at, 0700) < 0 && errno != EEXIST) return -1;
		p += n; if (*p) p++;
	}
	snprintf(out, PATH_MAX, "%s", at);
	return 0;
}

static pthread_mutex_t shm_lock = PTHREAD_MUTEX_INITIALIZER;
#define SHM_ATTACHED 64
static struct { void *addr; size_t size; } shm_attached[SHM_ATTACHED];

static int shm_path(int id, char *out)
{
	char dir[PATH_MAX];
	if (ipc_dir("tmp/.lunacy-shm", dir) < 0) return -1;
	snprintf(out, PATH_MAX, "%s/id-%d", dir, id);
	return 0;
}

int shmget(key_t key, size_t size, int flags)
{
	char dir[PATH_MAX], path[PATH_MAX], keyname[PATH_MAX], target[64];
	struct stat st;
	int id = -1, fd;
	if (ipc_dir("tmp/.lunacy-shm", dir) < 0) return -1;
	pthread_mutex_lock(&shm_lock);
	if (key != IPC_PRIVATE) {
		ssize_t n;
		snprintf(keyname, sizeof keyname, "%s/key-%08x", dir, (unsigned)key);
		snprintf(path, sizeof path, "%s", keyname);
		n = readlinkat(AT_FDCWD, path, target, sizeof target - 1);
		if (n > 0) {
			target[n] = 0;
			id = atoi(target + 3);
			if (shm_path(id, path) < 0 || stat(path, &st) < 0) {
				/* A link left by a segment that's gone: the key is free. */
				unlinkat(AT_FDCWD, keyname, 0); id = -1;
			} else {
				if ((flags & IPC_CREAT) && (flags & IPC_EXCL)) { errno = EEXIST; id = -1; }
				else if (size > (size_t)st.st_size) { errno = EINVAL; id = -1; }
				goto out;
			}
		}
		if (!(flags & IPC_CREAT)) { errno = ENOENT; goto out; }
	}
	if (size == 0) { errno = EINVAL; goto out; }
	for (int tries = 0; tries < 64; tries++) {
		static unsigned counter;
		int cand = (int)(((unsigned)getpid() * 2654435761u ^ (unsigned)time(NULL) * 40503u ^ ++counter * 97u) & 0x3fffffff) + 1;
		snprintf(path, sizeof path, "%s/id-%d", dir, cand);
		fd = openat(AT_FDCWD, path, O_RDWR | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
		if (fd < 0) { if (errno == EEXIST) continue; goto out; }
		if (ftruncate64(fd, (off64_t)size) < 0) { int e = errno; close(fd); unlinkat(AT_FDCWD, path, 0); errno = e; goto out; }
		close(fd);
		if (key != IPC_PRIVATE) {
			snprintf(target, sizeof target, "id-%d", cand);
			if (symlinkat(target, AT_FDCWD, keyname) < 0) { int e = errno; unlinkat(AT_FDCWD, path, 0); errno = e; goto out; }
			/* And the way back, for IPC_RMID: ".key-of-<id>" names the key's link. */
			char back[PATH_MAX];
			snprintf(back, sizeof back, "%s/.key-of-%d", dir, cand);
			if (symlinkat(keyname + strlen(dir) + 1, AT_FDCWD, back) < 0) { /* IPC_RMID then leaves the key's link, which shmget clears */ }
		}
		id = cand;
		break;
	}
out:
	pthread_mutex_unlock(&shm_lock);
	return id;
}

void *shmat(int id, const void *addr, int flags)
{
	char path[PATH_MAX];
	struct stat st;
	void *p;
	int fd, ro = (flags & SHM_RDONLY) != 0;
	if (shm_path(id, path) < 0) return (void *)-1;
	fd = openat(AT_FDCWD, path, (ro ? O_RDONLY : O_RDWR) | O_CLOEXEC);
	if (fd < 0) { errno = errno == ENOENT ? EINVAL : errno; return (void *)-1; }
	if (fstat(fd, &st) < 0) { close(fd); return (void *)-1; }
	if (addr && (flags & SHM_RND)) addr = (const void *)((uintptr_t)addr & ~(uintptr_t)(SHMLBA - 1));
	p = mmap((void *)addr, (size_t)st.st_size, PROT_READ | (ro ? 0 : PROT_WRITE) | ((flags & SHM_EXEC) ? PROT_EXEC : 0),
		MAP_SHARED | (addr ? MAP_FIXED : 0), fd, 0);
	close(fd);
	if (p == MAP_FAILED) return (void *)-1;
	pthread_mutex_lock(&shm_lock);
	for (int i = 0; i < SHM_ATTACHED; i++) if (!shm_attached[i].addr) { shm_attached[i].addr = p; shm_attached[i].size = (size_t)st.st_size; break; }
	pthread_mutex_unlock(&shm_lock);
	return p;
}

int shmdt(const void *addr)
{
	int r = -1;
	pthread_mutex_lock(&shm_lock);
	for (int i = 0; i < SHM_ATTACHED; i++) if (shm_attached[i].addr == addr) {
		r = munmap(shm_attached[i].addr, shm_attached[i].size);
		shm_attached[i].addr = NULL;
		break;
	}
	pthread_mutex_unlock(&shm_lock);
	if (r < 0 && errno != ENOMEM) errno = EINVAL;
	return r;
}

int shmctl(int id, int cmd, struct shmid_ds *buf)
{
	char path[PATH_MAX], dir[PATH_MAX], keyname[PATH_MAX], target[64], mine[64];
	struct stat st;
	if (shm_path(id, path) < 0 || stat(path, &st) < 0) { errno = EINVAL; return -1; }
	switch (cmd) {
	case IPC_STAT:
		if (!buf) { errno = EFAULT; return -1; }
		memset(buf, 0, sizeof *buf);
		buf->shm_perm.mode = (unsigned short)(st.st_mode & 0777);
		buf->shm_perm.uid = buf->shm_perm.cuid = st.st_uid;
		buf->shm_perm.gid = buf->shm_perm.cgid = st.st_gid;
		buf->shm_segsz = (size_t)st.st_size;
		buf->shm_nattch = 1;
		buf->shm_cpid = buf->shm_lpid = getpid();
		buf->shm_ctime = st.st_ctime; buf->shm_atime = buf->shm_dtime = st.st_atime;
		return 0;
	case IPC_SET:
		if (buf && fchmodat(AT_FDCWD, path, buf->shm_perm.mode & 0777, 0) < 0) return -1;
		return 0;
	case IPC_RMID:
		/* The key's link goes too, if it still names this segment (".key-of-<id>" leads back). */
		if (ipc_dir("tmp/.lunacy-shm", dir) == 0) {
			snprintf(mine, sizeof mine, "id-%d", id);
			snprintf(keyname, sizeof keyname, "%s/.key-of-%d", dir, id);
			ssize_t n = readlinkat(AT_FDCWD, keyname, target, sizeof target - 1);
			if (n > 0) {
				char link_path[PATH_MAX], what[64];
				target[n] = 0;
				snprintf(link_path, sizeof link_path, "%s/%s", dir, target);
				ssize_t m = readlinkat(AT_FDCWD, link_path, what, sizeof what - 1);
				if (m > 0) { what[m] = 0; if (strcmp(what, mine) == 0) unlinkat(AT_FDCWD, link_path, 0); }
			}
			unlinkat(AT_FDCWD, keyname, 0);
		}
		unlinkat(AT_FDCWD, path, 0);
		return 0;
	default:
		errno = EINVAL; return -1;
	}
}

/* POSIX shared memory and named semaphores, in the webOS root's /dev/shm. */
static int shm_name(const char *prefix, const char *name, char *out)
{
	char dir[PATH_MAX];
	while (name && *name == '/') name++;
	if (!name || !*name || strchr(name, '/') || strlen(name) > NAME_MAX - 4) { errno = EINVAL; return -1; }
	if (ipc_dir("dev/shm", dir) < 0) return -1;
	snprintf(out, PATH_MAX, "%s/%s%s", dir, prefix, name);
	return 0;
}

int shm_open(const char *name, int flags, mode_t mode)
{
	char path[PATH_MAX];
	if (shm_name("", name, path) < 0) return -1;
	return openat(AT_FDCWD, path, flags | O_NOFOLLOW | O_CLOEXEC, mode);
}

int shm_unlink(const char *name)
{
	char path[PATH_MAX];
	if (shm_name("", name, path) < 0) return -1;
	return unlinkat(AT_FDCWD, path, 0);
}

/* A named semaphore is a sem_t in a shared mapping of its file, as glibc's ("sem.<name>").
   glibc makes it under another name and links it in, so no one opens it half made; Android's
   sandbox refuses an app hard links, so here it is made in place (O_EXCL) and an opener that
   finds it not yet written waits for its creator. */
sem_t *sem_open(const char *name, int flags, ...)
{
	char path[PATH_MAX];
	mode_t mode = 0; unsigned value = 0;
	struct stat st;
	sem_t *s;
	int fd;
	if (flags & O_CREAT) { va_list ap; va_start(ap, flags); mode = (mode_t)va_arg(ap, int); value = va_arg(ap, unsigned); va_end(ap); }
	if (shm_name("sem.", name, path) < 0) return SEM_FAILED;
	if (value > SEM_VALUE_MAX) { errno = EINVAL; return SEM_FAILED; }
	for (;;) {
		if (!((flags & O_CREAT) && (flags & O_EXCL))) {
			fd = openat(AT_FDCWD, path, O_RDWR | O_NOFOLLOW | O_CLOEXEC);
			if (fd >= 0) {
				for (int i = 0; i < 1000 && fstat(fd, &st) == 0 && (size_t)st.st_size < sizeof(sem_t); i++) usleep(1000);
				if (fstat(fd, &st) < 0 || (size_t)st.st_size < sizeof(sem_t)) { close(fd); errno = EINVAL; return SEM_FAILED; }
				break;
			}
			if (errno != ENOENT || !(flags & O_CREAT)) return SEM_FAILED;
		}
		fd = openat(AT_FDCWD, path, O_RDWR | O_CREAT | O_EXCL | O_NOFOLLOW | O_CLOEXEC, mode ? mode : 0600);
		if (fd < 0) { if (errno == EEXIST && !(flags & O_EXCL)) continue; return SEM_FAILED; }
		sem_t init;
		if (sem_init(&init, 1, value) < 0 || write(fd, &init, sizeof init) != (ssize_t)sizeof init) {
			int e = errno; close(fd); unlinkat(AT_FDCWD, path, 0); errno = e; return SEM_FAILED;
		}
		break;
	}
	s = mmap(NULL, sizeof(sem_t), PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
	close(fd);
	return s == MAP_FAILED ? SEM_FAILED : s;
}

int sem_close(sem_t *s) { return munmap(s, sizeof(sem_t)); }

int sem_unlink(const char *name)
{
	char path[PATH_MAX];
	if (shm_name("sem.", name, path) < 0) return -1;
	return unlinkat(AT_FDCWD, path, 0);
}

#endif
