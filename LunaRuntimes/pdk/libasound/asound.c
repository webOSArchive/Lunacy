/*
 * libasound.so.2 for the PDK runtime (Docs/pdk.md, "6m. ALSA: VVVVVV").
 *
 * The TouchPad had alsa-lib in /usr/lib, and its "default" PCM played through the device's
 * sound server. Palm's PDK never offered ALSA, but an app built for the device can link it
 * by name: VVVVVV's port carries SDL2 inside its binary, and that SDL2 plays through ALSA.
 *
 * This is Lunacy's own, not alsa-lib: the playback half of the PCM API, written from ALSA's
 * documented interface, with "default" going to the shell on an 'A' connection, exactly as
 * Lunacy's SDL audio driver sends it (LunaRuntimes/pdk/sdl-lunacy/SDL_lunacyaudio.c), so the
 * shell plays it through an AudioTrack. Capture is not there: opening one fails with
 * -ENODEV, as on a device with no such PCM. The socket's own buffering is the pacing, as in
 * the SDL driver: a write blocks until the shell has taken some.
 *
 * Exported with alsa-lib's symbol versions (asound.map), which binaries linked against the
 * real library ask for.
 */

#include <errno.h>
#include <poll.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#include "lunacy_protocol.h"

/* From Lunacy's SDL 1.2 (SDL_lunacyvideo.c), which every PDK app has loaded. */
extern int LUNACY_Connect(const char *hello);
extern int LUNACY_Send(int sock, uint32_t type, uint32_t a, const void *payload, uint32_t len);

/* ALSA's values, as asoundlib.h gives them. */
enum { SND_PCM_STREAM_PLAYBACK = 0, SND_PCM_STREAM_CAPTURE = 1 };
enum { SND_PCM_NONBLOCK = 1 };
enum { SND_PCM_ACCESS_RW_INTERLEAVED = 3 };
enum { SND_PCM_FORMAT_S16_LE = 2 };
#define AUDIO_S16LSB 0x8010   /* SDL's name for the same, which the shell's 'A' stream takes */

typedef long snd_pcm_sframes_t;
typedef unsigned long snd_pcm_uframes_t;

#define MIN_RATE 4000
#define MAX_RATE 48000
#define DEFAULT_PERIOD 1024
#define DEFAULT_PERIODS 4

typedef struct {
	unsigned int rate, channels, periods;
	snd_pcm_uframes_t period;
	int format, access;
} snd_pcm_hw_params_t;

typedef struct {
	snd_pcm_uframes_t avail_min, start_threshold;
} snd_pcm_sw_params_t;

typedef struct {
	int card;
} snd_pcm_info_t;

typedef struct {
	int sock;           /* -1 until the first write, or with no shell (silent) */
	int opened;         /* LPDK_AUDIO_OPEN sent */
	int nonblock;
	snd_pcm_hw_params_t hw;
	snd_pcm_sw_params_t sw;
} snd_pcm_t;

static size_t frame_bytes(const snd_pcm_t *p)
{
	return (size_t)p->hw.channels * 2;
}

static void hw_defaults(snd_pcm_hw_params_t *h)
{
	h->rate = 44100; h->channels = 2; h->periods = DEFAULT_PERIODS;
	h->period = DEFAULT_PERIOD; h->format = SND_PCM_FORMAT_S16_LE;
	h->access = SND_PCM_ACCESS_RW_INTERLEAVED;
}

const char *snd_strerror(int err)
{
	if (err < 0) err = -err;
	return strerror(err);
}

/* ---- the PCM ---- */

int snd_pcm_open(snd_pcm_t **pcm, const char *name, int stream, int mode)
{
	snd_pcm_t *p;
	if (!pcm) return -EINVAL;
	*pcm = NULL;
	if (stream != SND_PCM_STREAM_PLAYBACK) return -ENODEV;
	/* One PCM, the TouchPad's "default"; anything named after hardware isn't here. */
	if (name && strcmp(name, "default") && strncmp(name, "default:", 8) && strcmp(name, "sysdefault")
	    && strncmp(name, "sysdefault:", 11) && strcmp(name, "plug:default"))
		return -ENOENT;
	p = calloc(1, sizeof *p);
	if (!p) return -ENOMEM;
	p->sock = -1;
	p->nonblock = (mode & SND_PCM_NONBLOCK) != 0;
	hw_defaults(&p->hw);
	p->sw.avail_min = p->hw.period;
	p->sw.start_threshold = 1;
	*pcm = p;
	return 0;
}

int snd_pcm_close(snd_pcm_t *p)
{
	if (!p) return -EINVAL;
	if (p->sock >= 0) {
		LUNACY_Send(p->sock, LPDK_AUDIO_CLOSE, 0, NULL, 0);
		close(p->sock);
	}
	free(p);
	return 0;
}

int snd_pcm_nonblock(snd_pcm_t *p, int nonblock)
{
	if (!p) return -EINVAL;
	p->nonblock = nonblock != 0;
	return 0;
}

/* The shell's stream starts with the first write, when the format is settled. */
static int ensure_open(snd_pcm_t *p)
{
	int32_t msg[4];
	if (p->opened) return 0;
	p->opened = 1;
	p->sock = LUNACY_Connect("A");
	if (p->sock < 0) {
		fprintf(stderr, "lunacy libasound: no shell to play to; running silent\n");
		return 0;
	}
	/* As SDL_lunacyaudio.c: a send buffer of one period keeps the app about as far ahead of
	   playback as the TouchPad's was, instead of the socket's seconds. */
	{
		int sndbuf = (int)(p->hw.period * frame_bytes(p));
		setsockopt(p->sock, SOL_SOCKET, SO_SNDBUF, &sndbuf, sizeof sndbuf);
	}
	msg[0] = (int32_t)p->hw.rate; msg[1] = AUDIO_S16LSB;
	msg[2] = (int32_t)p->hw.channels; msg[3] = (int32_t)p->hw.period;
	if (LUNACY_Send(p->sock, LPDK_AUDIO_OPEN, 0, msg, sizeof msg) < 0) {
		close(p->sock); p->sock = -1;
	}
	return 0;
}

snd_pcm_sframes_t snd_pcm_writei(snd_pcm_t *p, const void *buf, snd_pcm_uframes_t frames)
{
	if (!p || (!buf && frames)) return -EINVAL;
	ensure_open(p);
	if (!frames) return 0;
	if (p->sock < 0) {
		/* No shell: play silence at the stream's own pace, so a game's audio thread doesn't spin. */
		usleep((useconds_t)((unsigned long long)frames * 1000000ULL / p->hw.rate));
		return (snd_pcm_sframes_t)frames;
	}
	if (LUNACY_Send(p->sock, LPDK_AUDIO_DATA, 0, buf, (uint32_t)(frames * frame_bytes(p))) < 0) {
		close(p->sock); p->sock = -1;
		return -EIO;
	}
	return (snd_pcm_sframes_t)frames;
}

snd_pcm_sframes_t snd_pcm_readi(snd_pcm_t *p, void *buf, snd_pcm_uframes_t frames)
{
	(void)p; (void)buf; (void)frames;
	return -EBADFD;   /* only playback PCMs open */
}

/* Room for a whole buffer: the writes block on the socket instead, which the shell drains at
   the track's pace. */
snd_pcm_sframes_t snd_pcm_avail(snd_pcm_t *p)
{
	if (!p) return -EINVAL;
	return (snd_pcm_sframes_t)(p->hw.period * p->hw.periods);
}

int snd_pcm_wait(snd_pcm_t *p, int timeout)
{
	(void)timeout;
	return p ? 1 : -EINVAL;
}

int snd_pcm_prepare(snd_pcm_t *p) { return p ? 0 : -EINVAL; }
int snd_pcm_reset(snd_pcm_t *p) { return p ? 0 : -EINVAL; }
int snd_pcm_drain(snd_pcm_t *p) { return p ? 0 : -EINVAL; }

int snd_pcm_recover(snd_pcm_t *p, int err, int silent)
{
	(void)silent;
	if (!p) return -EINVAL;
	if (err == -EINTR || err == -EPIPE || err == -ESTRPIPE) return 0;
	return err;
}

/* ---- hardware parameters ---- */

size_t snd_pcm_hw_params_sizeof(void) { return sizeof(snd_pcm_hw_params_t); }

int snd_pcm_hw_params_any(snd_pcm_t *p, snd_pcm_hw_params_t *h)
{
	if (!p || !h) return -EINVAL;
	hw_defaults(h);
	return 0;
}

void snd_pcm_hw_params_copy(snd_pcm_hw_params_t *dst, const snd_pcm_hw_params_t *src)
{
	*dst = *src;
}

int snd_pcm_hw_params_set_access(snd_pcm_t *p, snd_pcm_hw_params_t *h, int access)
{
	(void)p;
	if (access != SND_PCM_ACCESS_RW_INTERLEAVED) return -EINVAL;
	h->access = access;
	return 0;
}

int snd_pcm_hw_params_set_format(snd_pcm_t *p, snd_pcm_hw_params_t *h, int format)
{
	(void)p;
	if (format != SND_PCM_FORMAT_S16_LE) return -EINVAL;
	h->format = format;
	return 0;
}

int snd_pcm_hw_params_set_channels(snd_pcm_t *p, snd_pcm_hw_params_t *h, unsigned int channels)
{
	(void)p;
	if (channels < 1 || channels > 2) return -EINVAL;
	h->channels = channels;
	return 0;
}

int snd_pcm_hw_params_get_channels(const snd_pcm_hw_params_t *h, unsigned int *val)
{
	*val = h->channels;
	return 0;
}

int snd_pcm_hw_params_set_rate_near(snd_pcm_t *p, snd_pcm_hw_params_t *h, unsigned int *val, int *dir)
{
	(void)p;
	unsigned int r = *val;
	if (r < MIN_RATE) r = MIN_RATE;
	if (r > MAX_RATE) r = MAX_RATE;
	h->rate = *val = r;
	if (dir) *dir = 0;
	return 0;
}

int snd_pcm_hw_params_set_period_size_near(snd_pcm_t *p, snd_pcm_hw_params_t *h, snd_pcm_uframes_t *val, int *dir)
{
	(void)p;
	snd_pcm_uframes_t f = *val;
	if (f < 32) f = 32;
	if (f > 16384) f = 16384;
	h->period = *val = f;
	if (dir) *dir = 0;
	return 0;
}

int snd_pcm_hw_params_get_period_size(const snd_pcm_hw_params_t *h, snd_pcm_uframes_t *val, int *dir)
{
	*val = h->period;
	if (dir) *dir = 0;
	return 0;
}

int snd_pcm_hw_params_set_periods_min(snd_pcm_t *p, snd_pcm_hw_params_t *h, unsigned int *val, int *dir)
{
	(void)p;
	if (*val < 2) *val = 2;
	if (h->periods < *val) h->periods = *val;
	if (dir) *dir = 0;
	return 0;
}

int snd_pcm_hw_params_set_periods_first(snd_pcm_t *p, snd_pcm_hw_params_t *h, unsigned int *val, int *dir)
{
	(void)p;
	if (h->periods < 2) h->periods = 2;
	*val = h->periods;
	if (dir) *dir = 0;
	return 0;
}

int snd_pcm_hw_params_get_periods(const snd_pcm_hw_params_t *h, unsigned int *val, int *dir)
{
	*val = h->periods;
	if (dir) *dir = 0;
	return 0;
}

int snd_pcm_hw_params_set_buffer_size_near(snd_pcm_t *p, snd_pcm_hw_params_t *h, snd_pcm_uframes_t *val)
{
	(void)p;
	snd_pcm_uframes_t want = *val;
	unsigned int n = (unsigned int)(want / h->period);
	if (n < 2) n = 2;
	if (n > 64) n = 64;
	h->periods = n;
	*val = h->period * n;
	return 0;
}

int snd_pcm_hw_params_get_buffer_size(const snd_pcm_hw_params_t *h, snd_pcm_uframes_t *val)
{
	*val = h->period * h->periods;
	return 0;
}

int snd_pcm_hw_params(snd_pcm_t *p, snd_pcm_hw_params_t *h)
{
	if (!p || !h) return -EINVAL;
	if (p->opened) return -EBUSY;   /* the stream's format is fixed once it plays */
	p->hw = *h;
	return 0;
}

/* ---- software parameters ---- */

size_t snd_pcm_sw_params_sizeof(void) { return sizeof(snd_pcm_sw_params_t); }

int snd_pcm_sw_params_current(snd_pcm_t *p, snd_pcm_sw_params_t *s)
{
	if (!p || !s) return -EINVAL;
	*s = p->sw;
	return 0;
}

int snd_pcm_sw_params_set_avail_min(snd_pcm_t *p, snd_pcm_sw_params_t *s, snd_pcm_uframes_t val)
{
	(void)p; s->avail_min = val; return 0;
}

int snd_pcm_sw_params_set_start_threshold(snd_pcm_t *p, snd_pcm_sw_params_t *s, snd_pcm_uframes_t val)
{
	(void)p; s->start_threshold = val; return 0;
}

int snd_pcm_sw_params(snd_pcm_t *p, snd_pcm_sw_params_t *s)
{
	if (!p || !s) return -EINVAL;
	p->sw = *s;
	return 0;
}

/* ---- names ---- */

int snd_pcm_info_malloc(snd_pcm_info_t **info)
{
	*info = calloc(1, sizeof **info);
	return *info ? 0 : -ENOMEM;
}

void snd_pcm_info_free(snd_pcm_info_t *info) { free(info); }

int snd_pcm_info(snd_pcm_t *p, snd_pcm_info_t *info)
{
	if (!p || !info) return -EINVAL;
	info->card = 0;
	return 0;
}

int snd_pcm_info_get_card(const snd_pcm_info_t *info) { return info->card; }
const char *snd_pcm_info_get_name(const snd_pcm_info_t *info) { (void)info; return "Lunacy"; }

int snd_card_get_name(int card, char **name)
{
	if (card != 0) return -ENODEV;
	*name = strdup("Lunacy");
	return *name ? 0 : -ENOMEM;
}

/* One device, "default", playback only. A hint is a NULL-ended array of strings in alsa-lib's
   "NAMEdefault|DESC...|IOIDOutput" form; get_hint hands out a copy of one field. */
int snd_device_name_hint(int card, const char *iface, void ***hints)
{
	void **h;
	(void)card;
	if (!hints) return -EINVAL;
	if (!iface || strcmp(iface, "pcm")) { *hints = calloc(1, sizeof(void *)); return *hints ? 0 : -ENOMEM; }
	h = calloc(2, sizeof(void *));
	if (!h) return -ENOMEM;
	h[0] = strdup("NAMEdefault|DESCDefault Audio Device|IOIDOutput");
	*hints = h;
	return 0;
}

char *snd_device_name_get_hint(const void *hint, const char *id)
{
	const char *s = hint;
	size_t idlen = strlen(id);
	while (s && *s) {
		const char *end = strchr(s, '|');
		size_t len = end ? (size_t)(end - s) : strlen(s);
		if (len >= idlen && !strncmp(s, id, idlen)) return strndup(s + idlen, len - idlen);
		s = end ? end + 1 : NULL;
	}
	return NULL;
}

int snd_device_name_free_hint(void **hints)
{
	void **h;
	if (!hints) return 0;
	for (h = hints; *h; h++) free(*h);
	free(hints);
	return 0;
}
