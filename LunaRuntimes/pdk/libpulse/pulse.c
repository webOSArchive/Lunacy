/*
 * libpulse.so.0 for the PDK runtime (Docs/pdk.md, "6n").
 *
 * The TouchPad's sound server was PulseAudio, and a binary built for the device can link its
 * client library by name: Classic, MotionApps' Palm OS engine as webOS Ports packaged it
 * (2026-12-20), plays Palm OS sound through libMA_PalmosLinuxDal.so, which links libpulse.so.0.
 * Palm's PDK never offered it.
 *
 * This is Lunacy's own, not PulseAudio: the asynchronous API's playback half with the threaded
 * main loop, written from PulseAudio's documented interface. Each playback stream is its own
 * 'A' connection to the shell, exactly as Lunacy's SDL audio driver and libasound send audio
 * (LunaRuntimes/pdk/sdl-lunacy/SDL_lunacyaudio.c), and the shell plays each through its own
 * AudioTrack, so Android mixes the streams as the sound server did. Samples go as signed 16-bit,
 * at most two channels, at the stream's own rate; the stream's volume is applied here.
 *
 * Pacing: a stream's sender thread hands its queue to the socket, whose send buffer is one
 * period, so a write blocks while the shell's track is full; the main loop asks the app for
 * more (the write callback) whenever the queue is below the stream's target length. The
 * defaults when an app gives no buffer attributes (Classic gives none) are a target of 250 ms
 * and requests of a quarter of that, not PulseAudio's two seconds: unmeasured on the TouchPad.
 *
 * Recording is not there: a record stream fails to connect (PA_ERR_NOTSUPPORTED), as on a
 * device with no source; ALSA's capture in libasound fails the same way. With no shell (a desk
 * test) playback is silent at the stream's pace.
 *
 * Exported with PulseAudio's symbol version, PULSE_0 (pulse.map).
 */

#include <errno.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#include "lunacy_protocol.h"

/* From Lunacy's SDL 1.2 (SDL_lunacyvideo.c), which every PDK app has loaded. */
extern int LUNACY_Connect(const char *hello);
extern int LUNACY_Send(int sock, uint32_t type, uint32_t a, const void *payload, uint32_t len);
#define AUDIO_S16LSB 0x8010

/* ---- PulseAudio's public types and values (pulse/def.h, sample.h, volume.h, mainloop-api.h) ---- */

typedef enum { PA_SAMPLE_U8, PA_SAMPLE_ALAW, PA_SAMPLE_ULAW, PA_SAMPLE_S16LE, PA_SAMPLE_S16BE,
	PA_SAMPLE_FLOAT32LE, PA_SAMPLE_FLOAT32BE, PA_SAMPLE_S32LE, PA_SAMPLE_S32BE,
	PA_SAMPLE_S24LE, PA_SAMPLE_S24BE, PA_SAMPLE_S24_32LE, PA_SAMPLE_S24_32BE, PA_SAMPLE_MAX,
	PA_SAMPLE_INVALID = -1 } pa_sample_format_t;
typedef struct { pa_sample_format_t format; uint32_t rate; uint8_t channels; } pa_sample_spec;
#define PA_CHANNELS_MAX 32
typedef uint32_t pa_volume_t;
#define PA_VOLUME_NORM 0x10000U
#define PA_VOLUME_MAX (UINT32_MAX / 2)
typedef struct { uint8_t channels; pa_volume_t values[PA_CHANNELS_MAX]; } pa_cvolume;
typedef struct { uint8_t channels; int map[PA_CHANNELS_MAX]; } pa_channel_map;
typedef struct { uint32_t maxlength, tlength, prebuf, minreq, fragsize; } pa_buffer_attr;
typedef uint64_t pa_usec_t;

typedef enum { PA_CONTEXT_UNCONNECTED, PA_CONTEXT_CONNECTING, PA_CONTEXT_AUTHORIZING,
	PA_CONTEXT_SETTING_NAME, PA_CONTEXT_READY, PA_CONTEXT_FAILED, PA_CONTEXT_TERMINATED } pa_context_state_t;
typedef enum { PA_STREAM_UNCONNECTED, PA_STREAM_CREATING, PA_STREAM_READY, PA_STREAM_FAILED,
	PA_STREAM_TERMINATED } pa_stream_state_t;
typedef enum { PA_OPERATION_RUNNING, PA_OPERATION_DONE, PA_OPERATION_CANCELLED } pa_operation_state_t;
enum { PA_STREAM_START_CORKED = 0x0001 };
enum { PA_OK, PA_ERR_ACCESS, PA_ERR_COMMAND, PA_ERR_INVALID, PA_ERR_EXIST, PA_ERR_NOENTITY,
	PA_ERR_CONNECTIONREFUSED, PA_ERR_PROTOCOL, PA_ERR_TIMEOUT, PA_ERR_AUTHKEY, PA_ERR_INTERNAL,
	PA_ERR_CONNECTIONTERMINATED, PA_ERR_KILLED, PA_ERR_INVALIDSERVER, PA_ERR_MODINITFAILED,
	PA_ERR_BADSTATE, PA_ERR_NODATA, PA_ERR_VERSION, PA_ERR_TOOLARGE, PA_ERR_NOTSUPPORTED,
	PA_ERR_UNKNOWN, PA_ERR_NOEXTENSION, PA_ERR_OBSOLETE, PA_ERR_NOTIMPLEMENTED, PA_ERR_FORKED,
	PA_ERR_IO, PA_ERR_BUSY, PA_ERR_MAX };

/* The main loop's vtable, laid out as PulseAudio's; Lunacy's loop has no sources to offer, so
   only userdata and quit are filled. An app that adds its own I/O or timer events through it
   would find NULL: none known does. */
typedef struct pa_mainloop_api {
	void *userdata;
	void *io_new, *io_enable, *io_free, *io_set_destroy;
	void *time_new, *time_restart, *time_free, *time_set_destroy;
	void *defer_new, *defer_enable, *defer_free, *defer_set_destroy;
	void (*quit)(struct pa_mainloop_api *a, int retval);
} pa_mainloop_api;

typedef struct pa_threaded_mainloop pa_threaded_mainloop;
typedef struct pa_context pa_context;
typedef struct pa_stream pa_stream;
typedef struct pa_operation pa_operation;
typedef struct pa_spawn_api pa_spawn_api;
typedef struct pa_proplist pa_proplist;
typedef void (*pa_context_notify_cb_t)(pa_context *c, void *userdata);
typedef void (*pa_context_success_cb_t)(pa_context *c, int success, void *userdata);
typedef void (*pa_stream_notify_cb_t)(pa_stream *s, void *userdata);
typedef void (*pa_stream_request_cb_t)(pa_stream *s, size_t nbytes, void *userdata);
typedef void (*pa_stream_success_cb_t)(pa_stream *s, int success, void *userdata);
typedef void (*pa_free_cb_t)(void *p);

/* ---- the objects ---- */

struct pa_threaded_mainloop {
	pthread_t thread;
	int running, quit;
	pthread_mutex_t lock;        /* recursive, as PulseAudio's */
	pthread_cond_t wake;         /* the loop: something to do */
	pthread_cond_t cond;         /* pa_threaded_mainloop_wait/signal */
	pthread_cond_t accept_cond;
	int waiting_accept;
	pa_mainloop_api api;
	pa_context *contexts;
};

struct pa_context {
	int refs;
	pa_threaded_mainloop *m;
	pa_context *next;
	pa_context_state_t state;
	int state_changed;
	pa_context_notify_cb_t state_cb; void *state_ud;
	int error;
	pa_stream *streams;
};

struct pa_stream {
	int refs;
	pa_context *c;
	pa_stream *next;
	pa_sample_spec spec;
	pa_stream_state_t state;
	int state_changed;
	pa_stream_notify_cb_t state_cb; void *state_ud;
	pa_stream_request_cb_t write_cb; void *write_ud;
	pa_stream_request_cb_t read_cb; void *read_ud;
	pa_stream_success_cb_t cork_cb; void *cork_ud; int cork_done;
	int record, corked;
	size_t frame, tlength, minreq, last_request;
	struct timespec last_asked;
	pa_volume_t volume;
	/* The queue to the shell, the sender's: its own lock, so a write never waits on the socket. */
	pthread_mutex_t qlock;
	pthread_cond_t qcond;
	unsigned char *queue; size_t queued, qcap;
	pthread_t sender; int sending, stop;
	int sock;
};

struct pa_operation { int refs; };
static pa_operation done_operation = { 1 };   /* every operation here is over when it returns */

int pa_stream_disconnect(pa_stream *s);
pa_stream *pa_stream_ref(pa_stream *s);
void pa_stream_unref(pa_stream *s);

/* ---- helpers ---- */

static size_t sample_bytes(pa_sample_format_t f)
{
	switch (f) {
	case PA_SAMPLE_U8: case PA_SAMPLE_ALAW: case PA_SAMPLE_ULAW: return 1;
	case PA_SAMPLE_S16LE: case PA_SAMPLE_S16BE: return 2;
	case PA_SAMPLE_S24LE: case PA_SAMPLE_S24BE: return 3;
	case PA_SAMPLE_FLOAT32LE: case PA_SAMPLE_FLOAT32BE: case PA_SAMPLE_S32LE: case PA_SAMPLE_S32BE:
	case PA_SAMPLE_S24_32LE: case PA_SAMPLE_S24_32BE: return 4;
	default: return 0;
	}
}

static int supported(pa_sample_format_t f)
{
	return f == PA_SAMPLE_U8 || f == PA_SAMPLE_S16LE || f == PA_SAMPLE_S16BE ||
		f == PA_SAMPLE_FLOAT32LE || f == PA_SAMPLE_S32LE;
}

static void wake(pa_threaded_mainloop *m) { if (m) pthread_cond_broadcast(&m->wake); }

static int16_t to_s16(const unsigned char *p, pa_sample_format_t f)
{
	switch (f) {
	case PA_SAMPLE_U8: return (int16_t)(((int)p[0] - 128) << 8);
	case PA_SAMPLE_S16LE: return (int16_t)(p[0] | p[1] << 8);
	case PA_SAMPLE_S16BE: return (int16_t)(p[1] | p[0] << 8);
	case PA_SAMPLE_S32LE: return (int16_t)(p[2] | p[3] << 8);
	case PA_SAMPLE_FLOAT32LE: {
		float v; memcpy(&v, p, 4);
		if (v > 1.0f) v = 1.0f;
		if (v < -1.0f) v = -1.0f;
		return (int16_t)(v * 32767.0f);
	}
	default: return 0;
	}
}

/* The stream's bytes as the shell takes them: S16, one or two channels, volume applied. */
static size_t convert(pa_stream *s, const unsigned char *in, size_t len, int16_t *out)
{
	size_t frames = len / s->frame, ss = sample_bytes(s->spec.format);
	int ch = s->spec.channels, outch = ch >= 2 ? 2 : 1;
	/* PulseAudio's software volume is cubic: linear = (v / NORM)^3. */
	double lin = (double)s->volume / PA_VOLUME_NORM; lin = lin * lin * lin;
	int32_t gain = (int32_t)(lin * 65536.0);
	for (size_t i = 0; i < frames; i++)
		for (int c = 0; c < outch; c++) {
			int32_t v = to_s16(in + i * s->frame + (size_t)c * ss, s->spec.format);
			if (gain != 65536) { v = (int32_t)(((int64_t)v * gain) >> 16); if (v > 32767) v = 32767; if (v < -32768) v = -32768; }
			out[i * outch + c] = (int16_t)v;
		}
	return frames * (size_t)outch * 2;
}

/* ---- the sender: one per playback stream ---- */

static void *sender_run(void *arg)
{
	pa_stream *s = arg;
	int outch = s->spec.channels >= 2 ? 2 : 1;
	size_t period = s->minreq;
	unsigned char *chunk = malloc(period);
	int16_t *pcm = malloc(period / s->frame * (size_t)outch * 2 + 4);
	s->sock = LUNACY_Connect("A");
	if (s->sock < 0) fprintf(stderr, "lunacy libpulse: no shell to play to; running silent\n");
	else {
		int32_t msg[4];
		int sndbuf = (int)(period / s->frame * (size_t)outch * 2);
		setsockopt(s->sock, SOL_SOCKET, SO_SNDBUF, &sndbuf, sizeof sndbuf);
		msg[0] = (int32_t)s->spec.rate; msg[1] = AUDIO_S16LSB; msg[2] = outch; msg[3] = (int32_t)(period / s->frame);
		if (LUNACY_Send(s->sock, LPDK_AUDIO_OPEN, 0, msg, sizeof msg) < 0) { close(s->sock); s->sock = -1; }
	}
	pthread_mutex_lock(&s->qlock);
	while (!s->stop) {
		size_t n;
		if (s->corked || s->queued == 0) { pthread_cond_wait(&s->qcond, &s->qlock); continue; }
		n = s->queued < period ? s->queued : period;
		n -= n % s->frame;
		if (!n) { pthread_cond_wait(&s->qcond, &s->qlock); continue; }
		memcpy(chunk, s->queue, n);
		memmove(s->queue, s->queue + n, s->queued - n);
		s->queued -= n;
		pthread_mutex_unlock(&s->qlock);
		wake(s->c ? s->c->m : NULL);   /* room for more: the loop asks the app */
		size_t bytes = convert(s, chunk, n, pcm);
		if (s->sock >= 0) {
			if (LUNACY_Send(s->sock, LPDK_AUDIO_DATA, 0, pcm, (uint32_t)bytes) < 0) { close(s->sock); s->sock = -1; }
		} else {
			/* Silent: keep the stream's pace. */
			struct timespec t = { 0, (long)((double)(n / s->frame) * 1e9 / s->spec.rate) };
			nanosleep(&t, NULL);
		}
		pthread_mutex_lock(&s->qlock);
	}
	pthread_mutex_unlock(&s->qlock);
	if (s->sock >= 0) { LUNACY_Send(s->sock, LPDK_AUDIO_CLOSE, 0, NULL, 0); close(s->sock); s->sock = -1; }
	free(chunk); free(pcm);
	return NULL;
}

/* ---- the loop: state changes and requests for data, under the lock, as PulseAudio's ---- */

static void set_context_state(pa_context *c, pa_context_state_t st) { c->state = st; c->state_changed = 1; wake(c->m); }
static void set_stream_state(pa_stream *s, pa_stream_state_t st) { s->state = st; s->state_changed = 1; if (s->c) wake(s->c->m); }

static double since(const struct timespec *t)
{
	struct timespec now; clock_gettime(CLOCK_MONOTONIC, &now);
	return (double)(now.tv_sec - t->tv_sec) + (double)(now.tv_nsec - t->tv_nsec) / 1e9;
}

/* One pass; whether anything happened. */
static int dispatch(pa_threaded_mainloop *m)
{
	for (pa_context *c = m->contexts; c; c = c->next) {
		if (c->state_changed) {
			c->state_changed = 0;
			/* Connecting goes through PulseAudio's steps, one callback each. */
			if (c->state == PA_CONTEXT_CONNECTING || c->state == PA_CONTEXT_AUTHORIZING || c->state == PA_CONTEXT_SETTING_NAME) {
				if (c->state_cb) c->state_cb(c, c->state_ud);
				if (c->state == PA_CONTEXT_CONNECTING || c->state == PA_CONTEXT_AUTHORIZING || c->state == PA_CONTEXT_SETTING_NAME)
					set_context_state(c, (pa_context_state_t)(c->state + 1));
			} else if (c->state_cb) c->state_cb(c, c->state_ud);
			return 1;   /* a callback may have changed the lists: start again */
		}
		/* Each stream is held while its callbacks run (one may let go of it), and the walk
		   starts again after any callback. */
		for (pa_stream *s = c->streams; s; s = s->next) {
			int acted = 0;
			pa_stream_ref(s);
			if (s->state_changed) {
				s->state_changed = 0; acted = 1;
				if (s->state == PA_STREAM_CREATING) {
					if (s->state_cb) s->state_cb(s, s->state_ud);
					if (s->state == PA_STREAM_CREATING) set_stream_state(s, PA_STREAM_READY);
				} else if (s->state_cb) s->state_cb(s, s->state_ud);
			} else if (s->cork_done) {
				s->cork_done = 0; acted = 1;
				if (s->cork_cb) { pa_stream_success_cb_t cb = s->cork_cb; s->cork_cb = NULL; cb(s, 1, s->cork_ud); }
			} else if (s->state == PA_STREAM_READY && !s->record && !s->corked && s->write_cb) {
				size_t queued, room;
				pthread_mutex_lock(&s->qlock); queued = s->queued; pthread_mutex_unlock(&s->qlock);
				room = queued < s->tlength ? s->tlength - queued : 0;
				room -= room % s->frame;
				/* As the server's requests: when there's room for a request's worth, and again
				   for the same room only once the stream has had time to play some. */
				if (room >= s->minreq && (room != s->last_request || since(&s->last_asked) > 0.02)) {
					s->last_request = room; clock_gettime(CLOCK_MONOTONIC, &s->last_asked);
					s->write_cb(s, room, s->write_ud); acted = 1;
				}
			}
			pa_stream_unref(s);
			if (acted) return 1;
		}
	}
	return 0;
}

static void *loop_run(void *arg)
{
	pa_threaded_mainloop *m = arg;
	pthread_mutex_lock(&m->lock);
	while (!m->quit) {
		if (dispatch(m)) continue;
		/* A playing stream is asked again on a timer (its app may have written nothing); with
		   none, the loop sleeps until a call wakes it, or a second at most, in case a call
		   came from a thread that didn't hold the lock as PulseAudio asks. */
		int playing = 0;
		for (pa_context *c = m->contexts; c && !playing; c = c->next)
			for (pa_stream *s = c->streams; s; s = s->next)
				if (s->state == PA_STREAM_READY && !s->record && !s->corked && s->write_cb) { playing = 1; break; }
		struct timespec until; clock_gettime(CLOCK_REALTIME, &until);
		if (!playing) until.tv_sec += 1;
		else { until.tv_nsec += 10 * 1000000L; if (until.tv_nsec >= 1000000000L) { until.tv_sec++; until.tv_nsec -= 1000000000L; } }
		pthread_cond_timedwait(&m->wake, &m->lock, &until);
	}
	pthread_mutex_unlock(&m->lock);
	return NULL;
}

/* ---- pa_threaded_mainloop ---- */

static void api_quit(pa_mainloop_api *a, int retval) { (void)retval; pa_threaded_mainloop *m = a->userdata; m->quit = 1; wake(m); }

pa_threaded_mainloop *pa_threaded_mainloop_new(void)
{
	pa_threaded_mainloop *m = calloc(1, sizeof *m);
	pthread_mutexattr_t a;
	if (!m) return NULL;
	pthread_mutexattr_init(&a); pthread_mutexattr_settype(&a, PTHREAD_MUTEX_RECURSIVE);
	pthread_mutex_init(&m->lock, &a); pthread_mutexattr_destroy(&a);
	pthread_cond_init(&m->wake, NULL); pthread_cond_init(&m->cond, NULL); pthread_cond_init(&m->accept_cond, NULL);
	m->api.userdata = m; m->api.quit = api_quit;
	return m;
}

int pa_threaded_mainloop_start(pa_threaded_mainloop *m)
{
	if (!m || m->running) return -1;
	m->quit = 0;
	if (pthread_create(&m->thread, NULL, loop_run, m) != 0) return -1;
	m->running = 1;
	return 0;
}

void pa_threaded_mainloop_stop(pa_threaded_mainloop *m)
{
	if (!m || !m->running) return;
	pthread_mutex_lock(&m->lock); m->quit = 1; wake(m); pthread_mutex_unlock(&m->lock);
	if (!pthread_equal(pthread_self(), m->thread)) pthread_join(m->thread, NULL);
	m->running = 0;
}

void pa_threaded_mainloop_free(pa_threaded_mainloop *m)
{
	if (!m) return;
	pa_threaded_mainloop_stop(m);
	pthread_mutex_destroy(&m->lock);
	free(m);
}

void pa_threaded_mainloop_lock(pa_threaded_mainloop *m) { if (m) pthread_mutex_lock(&m->lock); }
void pa_threaded_mainloop_unlock(pa_threaded_mainloop *m) { if (m) pthread_mutex_unlock(&m->lock); }
void pa_threaded_mainloop_wait(pa_threaded_mainloop *m) { if (m) pthread_cond_wait(&m->cond, &m->lock); }
void pa_threaded_mainloop_signal(pa_threaded_mainloop *m, int wait_for_accept)
{
	if (!m) return;
	pthread_cond_broadcast(&m->cond);
	if (wait_for_accept) { m->waiting_accept = 1; while (m->waiting_accept) pthread_cond_wait(&m->accept_cond, &m->lock); }
}
void pa_threaded_mainloop_accept(pa_threaded_mainloop *m) { if (m) { m->waiting_accept = 0; pthread_cond_signal(&m->accept_cond); } }
int pa_threaded_mainloop_in_thread(pa_threaded_mainloop *m) { return m && m->running && pthread_equal(pthread_self(), m->thread); }
int pa_threaded_mainloop_get_retval(pa_threaded_mainloop *m) { (void)m; return 0; }
pa_mainloop_api *pa_threaded_mainloop_get_api(pa_threaded_mainloop *m) { return m ? &m->api : NULL; }

/* ---- pa_context ---- */

pa_context *pa_context_new(pa_mainloop_api *api, const char *name)
{
	pa_context *c;
	(void)name;
	if (!api || !api->userdata) return NULL;
	c = calloc(1, sizeof *c);
	if (!c) return NULL;
	c->refs = 1; c->m = api->userdata; c->state = PA_CONTEXT_UNCONNECTED;
	pthread_mutex_lock(&c->m->lock);
	c->next = c->m->contexts; c->m->contexts = c;
	pthread_mutex_unlock(&c->m->lock);
	return c;
}
pa_context *pa_context_new_with_proplist(pa_mainloop_api *api, const char *name, pa_proplist *p) { (void)p; return pa_context_new(api, name); }

int pa_context_connect(pa_context *c, const char *server, int flags, const pa_spawn_api *api)
{
	(void)server; (void)flags; (void)api;
	if (!c) return -PA_ERR_INVALID;
	if (c->state != PA_CONTEXT_UNCONNECTED) { c->error = PA_ERR_BADSTATE; return -PA_ERR_BADSTATE; }
	set_context_state(c, PA_CONTEXT_CONNECTING);
	return 0;
}

void pa_context_disconnect(pa_context *c)
{
	if (!c) return;
	for (pa_stream *s = c->streams; s; s = s->next)
		if (s->state == PA_STREAM_READY || s->state == PA_STREAM_CREATING) pa_stream_disconnect(s);
	c->state = PA_CONTEXT_TERMINATED; c->state_changed = 0;
	if (c->state_cb) c->state_cb(c, c->state_ud);
}

void pa_context_set_state_callback(pa_context *c, pa_context_notify_cb_t cb, void *ud) { if (c) { c->state_cb = cb; c->state_ud = ud; } }
pa_context_state_t pa_context_get_state(pa_context *c) { return c ? c->state : PA_CONTEXT_FAILED; }
int pa_context_errno(pa_context *c) { return c ? c->error : PA_ERR_INVALID; }
pa_context *pa_context_ref(pa_context *c) { if (c) c->refs++; return c; }
void pa_context_unref(pa_context *c)
{
	if (!c || --c->refs > 0) return;
	pa_threaded_mainloop *m = c->m;
	pthread_mutex_lock(&m->lock);
	for (pa_context **p = &m->contexts; *p; p = &(*p)->next) if (*p == c) { *p = c->next; break; }
	pthread_mutex_unlock(&m->lock);
	free(c);
}
const char *pa_context_get_server(pa_context *c) { (void)c; return "lunacy"; }
uint32_t pa_context_get_protocol_version(pa_context *c) { (void)c; return 13; }
uint32_t pa_context_get_server_protocol_version(pa_context *c) { (void)c; return 13; }

/* ---- pa_stream ---- */

pa_stream *pa_stream_new(pa_context *c, const char *name, const pa_sample_spec *ss, const pa_channel_map *map)
{
	pa_stream *s;
	(void)name; (void)map;
	if (!c || !ss || !ss->channels || ss->channels > PA_CHANNELS_MAX || ss->rate < 1000 || ss->rate > 192000) { if (c) c->error = PA_ERR_INVALID; return NULL; }
	if (!supported(ss->format)) { c->error = PA_ERR_NOTSUPPORTED; return NULL; }
	s = calloc(1, sizeof *s);
	if (!s) return NULL;
	s->refs = 1; s->c = c; s->spec = *ss; s->state = PA_STREAM_UNCONNECTED; s->sock = -1;
	s->frame = sample_bytes(ss->format) * ss->channels;
	s->volume = PA_VOLUME_NORM;
	pthread_mutex_init(&s->qlock, NULL); pthread_cond_init(&s->qcond, NULL);
	pthread_mutex_lock(&c->m->lock);
	s->next = c->streams; c->streams = s;
	pthread_mutex_unlock(&c->m->lock);
	return s;
}
pa_stream *pa_stream_new_with_proplist(pa_context *c, const char *name, const pa_sample_spec *ss, const pa_channel_map *map, pa_proplist *p) { (void)p; return pa_stream_new(c, name, ss, map); }

static void buffer(pa_stream *s, const pa_buffer_attr *attr)
{
	size_t second = (size_t)s->spec.rate * s->frame;
	s->tlength = second / 4; s->minreq = s->tlength / 4;
	if (attr && attr->tlength != (uint32_t)-1 && attr->tlength) s->tlength = attr->tlength;
	if (attr && attr->minreq != (uint32_t)-1 && attr->minreq) s->minreq = attr->minreq;
	if (s->tlength < s->frame * 64) s->tlength = s->frame * 64;
	if (s->minreq > s->tlength) s->minreq = s->tlength;
	if (s->minreq < s->frame * 16) s->minreq = s->frame * 16;
	s->tlength -= s->tlength % s->frame; s->minreq -= s->minreq % s->frame;
	s->qcap = s->tlength * 2;
	s->queue = malloc(s->qcap);
}

int pa_stream_connect_playback(pa_stream *s, const char *dev, const pa_buffer_attr *attr, int flags, const pa_cvolume *volume, pa_stream *sync)
{
	(void)dev; (void)sync;
	if (!s) return -PA_ERR_INVALID;
	if (s->state != PA_STREAM_UNCONNECTED) { s->c->error = PA_ERR_BADSTATE; return -PA_ERR_BADSTATE; }
	if (s->c->state != PA_CONTEXT_READY) { s->c->error = PA_ERR_BADSTATE; return -PA_ERR_BADSTATE; }
	buffer(s, attr);
	if (!s->queue) { s->c->error = PA_ERR_INTERNAL; return -PA_ERR_INTERNAL; }
	if (volume && volume->channels) s->volume = volume->values[0] > PA_VOLUME_MAX ? PA_VOLUME_MAX : volume->values[0];
	s->corked = (flags & PA_STREAM_START_CORKED) != 0;
	s->stop = 0;
	if (pthread_create(&s->sender, NULL, sender_run, s) != 0) { s->c->error = PA_ERR_INTERNAL; return -PA_ERR_INTERNAL; }
	s->sending = 1;
	set_stream_state(s, PA_STREAM_CREATING);
	return 0;
}

int pa_stream_connect_record(pa_stream *s, const char *dev, const pa_buffer_attr *attr, int flags)
{
	(void)dev; (void)attr; (void)flags;
	if (!s) return -PA_ERR_INVALID;
	s->record = 1;
	s->c->error = PA_ERR_NOTSUPPORTED;
	fprintf(stderr, "lunacy libpulse: no recording; the record stream fails\n");
	return -PA_ERR_NOTSUPPORTED;
}

int pa_stream_disconnect(pa_stream *s)
{
	if (!s) return -PA_ERR_INVALID;
	if (s->state != PA_STREAM_READY && s->state != PA_STREAM_CREATING) { if (s->c) s->c->error = PA_ERR_BADSTATE; return -PA_ERR_BADSTATE; }
	if (s->sending) {
		pthread_mutex_lock(&s->qlock); s->stop = 1; pthread_cond_broadcast(&s->qcond); pthread_mutex_unlock(&s->qlock);
		pthread_join(s->sender, NULL);
		s->sending = 0;
	}
	s->state = PA_STREAM_TERMINATED; s->state_changed = 0;
	if (s->state_cb) s->state_cb(s, s->state_ud);
	return 0;
}

int pa_stream_write(pa_stream *s, const void *data, size_t nbytes, pa_free_cb_t free_cb, int64_t offset, int seek)
{
	(void)offset; (void)seek;
	if (!s || (!data && nbytes)) return -PA_ERR_INVALID;
	if (s->state != PA_STREAM_READY || s->record) { s->c->error = PA_ERR_BADSTATE; return -PA_ERR_BADSTATE; }
	if (nbytes % s->frame) { s->c->error = PA_ERR_INVALID; return -PA_ERR_INVALID; }
	pthread_mutex_lock(&s->qlock);
	if (s->queued + nbytes > s->qcap) {
		size_t cap = s->qcap; while (cap < s->queued + nbytes) cap *= 2;
		unsigned char *q = realloc(s->queue, cap);
		if (!q) { pthread_mutex_unlock(&s->qlock); s->c->error = PA_ERR_INTERNAL; return -PA_ERR_INTERNAL; }
		s->queue = q; s->qcap = cap;
	}
	memcpy(s->queue + s->queued, data, nbytes);
	s->queued += nbytes;
	pthread_cond_broadcast(&s->qcond);
	pthread_mutex_unlock(&s->qlock);
	if (free_cb) free_cb((void *)data);
	return 0;
}

size_t pa_stream_writable_size(pa_stream *s)
{
	size_t q;
	if (!s || s->state != PA_STREAM_READY || s->record) return (size_t)-1;
	pthread_mutex_lock(&s->qlock); q = s->queued; pthread_mutex_unlock(&s->qlock);
	return q < s->tlength ? (s->tlength - q) - (s->tlength - q) % s->frame : 0;
}

pa_operation *pa_stream_cork(pa_stream *s, int b, pa_stream_success_cb_t cb, void *ud)
{
	if (!s || s->state != PA_STREAM_READY) { if (s && s->c) s->c->error = PA_ERR_BADSTATE; return NULL; }
	pthread_mutex_lock(&s->qlock); s->corked = b != 0; pthread_cond_broadcast(&s->qcond); pthread_mutex_unlock(&s->qlock);
	s->cork_cb = cb; s->cork_ud = ud; s->cork_done = 1;
	wake(s->c->m);
	return &done_operation;
}
int pa_stream_is_corked(pa_stream *s) { if (!s || s->state != PA_STREAM_READY) return -PA_ERR_BADSTATE; return s->corked; }

pa_operation *pa_stream_flush(pa_stream *s, pa_stream_success_cb_t cb, void *ud)
{
	if (!s || s->state != PA_STREAM_READY) return NULL;
	pthread_mutex_lock(&s->qlock); s->queued = 0; pthread_mutex_unlock(&s->qlock);
	s->cork_cb = cb; s->cork_ud = ud; s->cork_done = 1; wake(s->c->m);
	return &done_operation;
}
pa_operation *pa_stream_drain(pa_stream *s, pa_stream_success_cb_t cb, void *ud) { return pa_stream_flush(s, cb, ud); }
pa_operation *pa_stream_trigger(pa_stream *s, pa_stream_success_cb_t cb, void *ud)
{
	if (!s || s->state != PA_STREAM_READY) return NULL;
	s->cork_cb = cb; s->cork_ud = ud; s->cork_done = 1; wake(s->c->m);
	return &done_operation;
}

/* No recording, so never data to read. */
int pa_stream_peek(pa_stream *s, const void **data, size_t *nbytes)
{
	if (data) *data = NULL;
	if (nbytes) *nbytes = 0;
	return s && s->state == PA_STREAM_READY && s->record ? 0 : -PA_ERR_BADSTATE;
}
int pa_stream_drop(pa_stream *s) { (void)s; return -PA_ERR_BADSTATE; }
size_t pa_stream_readable_size(pa_stream *s) { (void)s; return (size_t)-1; }

void pa_stream_set_state_callback(pa_stream *s, pa_stream_notify_cb_t cb, void *ud) { if (s) { s->state_cb = cb; s->state_ud = ud; } }
void pa_stream_set_write_callback(pa_stream *s, pa_stream_request_cb_t cb, void *ud) { if (s) { s->write_cb = cb; s->write_ud = ud; if (s->c) wake(s->c->m); } }
void pa_stream_set_read_callback(pa_stream *s, pa_stream_request_cb_t cb, void *ud) { if (s) { s->read_cb = cb; s->read_ud = ud; } }
pa_stream_state_t pa_stream_get_state(pa_stream *s) { return s ? s->state : PA_STREAM_FAILED; }
pa_context *pa_stream_get_context(pa_stream *s) { return s ? s->c : NULL; }
const pa_sample_spec *pa_stream_get_sample_spec(pa_stream *s) { return s ? &s->spec : NULL; }
pa_stream *pa_stream_ref(pa_stream *s) { if (s) s->refs++; return s; }
void pa_stream_unref(pa_stream *s)
{
	if (!s || --s->refs > 0) return;
	if (s->state == PA_STREAM_READY || s->state == PA_STREAM_CREATING) pa_stream_disconnect(s);
	pa_context *c = s->c;
	pthread_mutex_lock(&c->m->lock);
	for (pa_stream **p = &c->streams; *p; p = &(*p)->next) if (*p == s) { *p = s->next; break; }
	pthread_mutex_unlock(&c->m->lock);
	free(s->queue); free(s);
}

/* ---- pa_operation ---- */

pa_operation *pa_operation_ref(pa_operation *o) { return o; }
void pa_operation_unref(pa_operation *o) { (void)o; }
pa_operation_state_t pa_operation_get_state(pa_operation *o) { (void)o; return PA_OPERATION_DONE; }
void pa_operation_cancel(pa_operation *o) { (void)o; }

/* ---- samples, volumes, memory, errors ---- */

pa_cvolume *pa_cvolume_set(pa_cvolume *a, unsigned channels, pa_volume_t v)
{
	if (!a || channels == 0 || channels > PA_CHANNELS_MAX) return NULL;
	a->channels = (uint8_t)channels;
	for (unsigned i = 0; i < channels; i++) a->values[i] = v;
	return a;
}
pa_cvolume *pa_cvolume_init(pa_cvolume *a) { if (a) memset(a, 0, sizeof *a); return a; }
size_t pa_sample_size(const pa_sample_spec *ss) { return ss ? sample_bytes(ss->format) : 0; }
size_t pa_frame_size(const pa_sample_spec *ss) { return ss ? sample_bytes(ss->format) * ss->channels : 0; }
size_t pa_bytes_per_second(const pa_sample_spec *ss) { return ss ? pa_frame_size(ss) * ss->rate : 0; }
int pa_sample_spec_valid(const pa_sample_spec *ss) { return ss && sample_bytes(ss->format) && ss->channels && ss->channels <= PA_CHANNELS_MAX && ss->rate; }
size_t pa_usec_to_bytes(pa_usec_t t, const pa_sample_spec *ss) { return ss ? (size_t)(t * ss->rate / 1000000) * pa_frame_size(ss) : 0; }
pa_usec_t pa_bytes_to_usec(uint64_t len, const pa_sample_spec *ss) { size_t f = pa_frame_size(ss); return f && ss->rate ? (len / f) * 1000000 / ss->rate : 0; }

void *pa_xmalloc(size_t n) { void *p = malloc(n ? n : 1); if (!p) abort(); return p; }
void *pa_xmalloc0(size_t n) { void *p = calloc(1, n ? n : 1); if (!p) abort(); return p; }
void *pa_xrealloc(void *p, size_t n) { p = realloc(p, n ? n : 1); if (!p) abort(); return p; }
char *pa_xstrdup(const char *s) { if (!s) return NULL; char *r = strdup(s); if (!r) abort(); return r; }
void pa_xfree(void *p) { free(p); }

const char *pa_strerror(int error)
{
	static const char *const text[PA_ERR_MAX] = {
		"OK", "Access denied", "Unknown command", "Invalid argument", "Entity exists",
		"No such entity", "Connection refused", "Protocol error", "Timeout",
		"No authentication key", "Internal error", "Connection terminated", "Entity killed",
		"Invalid server", "Module initialization failed", "Bad state", "No data",
		"Incompatible protocol version", "Too large", "Not supported", "Unknown error code",
		"No such extension", "Obsolete functionality", "Missing implementation",
		"Client forked", "Input/Output error", "Device or resource busy" };
	if (error < 0) error = -error;
	return error < PA_ERR_MAX ? text[error] : NULL;
}

const char *pa_get_library_version(void) { return "0.9.22-lunacy"; }
