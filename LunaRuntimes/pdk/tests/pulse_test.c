/* Host test of libpulse/pulse.c with no shell (silent playback at the stream's pace): the
   context's and stream's states arrive in PulseAudio's order through the threaded main loop,
   the write callback is asked about as fast as the stream plays, a corked stream isn't asked,
   and recording fails as a device with no source. */
#include <stdint.h>
#include <stdio.h>
#include <time.h>
int LUNACY_Connect(const char *hello) { (void)hello; return -1; }
int LUNACY_Send(int sock, uint32_t type, uint32_t a, const void *payload, uint32_t len) { (void)sock; (void)type; (void)a; (void)payload; (void)len; return -1; }
#include "../libpulse/pulse.c"

static int failures;
#define CHECK(cond, what) do { if (!(cond)) { fprintf(stderr, "pulse_test: FAIL %s\n", what); failures++; } } while (0)

static int context_states[16], ncontext;
static int stream_states[16], nstream;
static size_t written;

static void on_context(pa_context *c, void *u) { (void)u; if (ncontext < 16) context_states[ncontext++] = pa_context_get_state(c); }
static void on_stream(pa_stream *s, void *u) { (void)u; if (nstream < 16) stream_states[nstream++] = pa_stream_get_state(s); }
static void on_write(pa_stream *s, size_t n, void *u)
{
	static char zeros[1 << 16];
	(void)u;
	while (n) { size_t k = n < sizeof zeros ? n : sizeof zeros; pa_stream_write(s, zeros, k, NULL, 0, 0); written += k; n -= k; }
}

static void sleep_ms(int ms) { struct timespec t = { ms / 1000, (ms % 1000) * 1000000L }; nanosleep(&t, NULL); }

int main(void)
{
	pa_threaded_mainloop *m = pa_threaded_mainloop_new();
	pa_context *c = pa_context_new(pa_threaded_mainloop_get_api(m), "test");
	pa_context_set_state_callback(c, on_context, NULL);
	CHECK(pa_context_connect(c, NULL, 0, NULL) == 0, "connect");
	CHECK(pa_threaded_mainloop_start(m) == 0, "start");
	for (int i = 0; i < 100 && pa_context_get_state(c) != PA_CONTEXT_READY; i++) sleep_ms(10);
	CHECK(ncontext == 4 && context_states[0] == PA_CONTEXT_CONNECTING && context_states[3] == PA_CONTEXT_READY, "the context's states, in order");

	pa_sample_spec ss = { PA_SAMPLE_S16LE, 8000, 1 };   /* 16000 bytes a second */
	pa_threaded_mainloop_lock(m);
	pa_stream *s = pa_stream_new(c, "out", &ss, NULL);
	pa_stream_set_state_callback(s, on_stream, NULL);
	pa_stream_set_write_callback(s, on_write, NULL);
	pa_cvolume v; pa_cvolume_set(&v, 1, PA_VOLUME_NORM);
	CHECK(pa_stream_connect_playback(s, NULL, NULL, 0, &v, NULL) == 0, "connect_playback");
	pa_threaded_mainloop_unlock(m);
	for (int i = 0; i < 100 && pa_stream_get_state(s) != PA_STREAM_READY; i++) sleep_ms(10);
	CHECK(nstream == 2 && stream_states[0] == PA_STREAM_CREATING && stream_states[1] == PA_STREAM_READY, "the stream's states, in order");

	/* In one second, about a second's worth plus the target length (250 ms) is asked for. */
	sleep_ms(1000);
	pa_threaded_mainloop_lock(m); size_t in_a_second = written; pa_threaded_mainloop_unlock(m);
	CHECK(in_a_second > 14000 && in_a_second < 24000, "paced at the stream's rate");

	pa_threaded_mainloop_lock(m);
	CHECK(pa_stream_cork(s, 1, NULL, NULL) != NULL, "cork");
	CHECK(pa_stream_is_corked(s) == 1, "is_corked");
	pa_threaded_mainloop_unlock(m);
	sleep_ms(100);
	pa_threaded_mainloop_lock(m); size_t at_cork = written; pa_threaded_mainloop_unlock(m);
	sleep_ms(500);
	pa_threaded_mainloop_lock(m); size_t later = written; pa_threaded_mainloop_unlock(m);
	CHECK(later == at_cork, "a corked stream isn't asked");

	pa_threaded_mainloop_lock(m);
	pa_sample_spec alaw = { PA_SAMPLE_ALAW, 8000, 1 };
	CHECK(pa_stream_new(c, "alaw", &alaw, NULL) == NULL && pa_context_errno(c) == PA_ERR_NOTSUPPORTED, "an unplayable format is refused");
	pa_stream *r = pa_stream_new(c, "in", &ss, NULL);
	CHECK(pa_stream_connect_record(r, NULL, NULL, 0) < 0 && pa_context_errno(c) == PA_ERR_NOTSUPPORTED, "recording fails");
	CHECK(pa_stream_disconnect(s) == 0 && pa_stream_get_state(s) == PA_STREAM_TERMINATED, "disconnect");
	pa_stream_unref(s); pa_stream_unref(r);
	pa_context_disconnect(c);
	CHECK(pa_context_get_state(c) == PA_CONTEXT_TERMINATED, "context terminated");
	pa_context_unref(c);
	pa_threaded_mainloop_unlock(m);
	pa_threaded_mainloop_stop(m);
	pa_threaded_mainloop_free(m);

	if (failures) { fprintf(stderr, "pulse_test: %d failed\n", failures); return 1; }
	printf("pulse_test: ok\n");
	return 0;
}
