/**
 * audioguy: pulseaudio helpers
 */

#if !defined(AUDIOGUY_PA_H)
#define AUDIOGUY_PA_H

#include "audioguy.h"

void *
ag_pa_capture_open(const char *app_name, const struct ag_format *fmt);
void *
ag_pa_play_open(const char *app_name, const struct ag_format *fmt);
int
ag_pa_capture_read(void *handle, void *data, int bytes);
int
ag_pa_play_write(void *handle, const void *data, int bytes);
int
ag_pa_play_latency_ms(void *handle);
void
ag_pa_close(void *handle);

#endif
