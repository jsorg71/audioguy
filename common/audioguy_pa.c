/**
 * audioguy: pulseaudio helpers
 */

#include <stdio.h>
#include <string.h>

#include <pulse/simple.h>
#include <pulse/error.h>

#include "audioguy_pa.h"

/*****************************************************************************/
static void *
ag_pa_open(const char *app_name, const struct ag_format *fmt,
           pa_stream_direction_t dir, const char *stream_name)
{
    pa_simple *s;
    pa_sample_spec ss;
    pa_buffer_attr ba;
    int frame_bytes;
    int error;

    ss.format = PA_SAMPLE_S16LE;
    ss.rate = fmt->rate;
    ss.channels = fmt->channels;
    frame_bytes = fmt->rate * fmt->channels * 2 * fmt->frame_ms / 1000;
    memset(&ba, 0xFF, sizeof(ba)); /* (uint32_t) -1 = default */
    if (dir == PA_STREAM_RECORD)
    {
        ba.fragsize = frame_bytes;
    }
    else
    {
        ba.tlength = frame_bytes * 3;
        ba.prebuf = frame_bytes;
    }
    s = pa_simple_new(NULL, app_name, dir, NULL, stream_name, &ss,
                      NULL, &ba, &error);
    if (s == NULL)
    {
        fprintf(stderr, "ag_pa_open: pa_simple_new failed: %s\n",
                pa_strerror(error));
    }
    return s;
}

/*****************************************************************************/
void *
ag_pa_capture_open(const char *app_name, const struct ag_format *fmt)
{
    return ag_pa_open(app_name, fmt, PA_STREAM_RECORD, "capture");
}

/*****************************************************************************/
void *
ag_pa_play_open(const char *app_name, const struct ag_format *fmt)
{
    return ag_pa_open(app_name, fmt, PA_STREAM_PLAYBACK, "playback");
}

/*****************************************************************************/
int
ag_pa_capture_read(void *handle, void *data, int bytes)
{
    int error;

    if (pa_simple_read((pa_simple *) handle, data, bytes, &error) < 0)
    {
        fprintf(stderr, "ag_pa_capture_read: %s\n", pa_strerror(error));
        return 1;
    }
    return 0;
}

/*****************************************************************************/
int
ag_pa_play_write(void *handle, const void *data, int bytes)
{
    int error;

    if (pa_simple_write((pa_simple *) handle, data, bytes, &error) < 0)
    {
        fprintf(stderr, "ag_pa_play_write: %s\n", pa_strerror(error));
        return 1;
    }
    return 0;
}

/*****************************************************************************/
int
ag_pa_play_latency_ms(void *handle)
{
    pa_usec_t usec;
    int error;

    usec = pa_simple_get_latency((pa_simple *) handle, &error);
    if (usec == (pa_usec_t) -1)
    {
        return -1;
    }
    return (int) (usec / 1000);
}

/*****************************************************************************/
void
ag_pa_close(void *handle)
{
    if (handle != NULL)
    {
        pa_simple_free((pa_simple *) handle);
    }
}
