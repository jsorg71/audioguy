/**
 * audioguy: opus codec helpers
 */

#if !defined(AUDIOGUY_OPUS_H)
#define AUDIOGUY_OPUS_H

#include "audioguy.h"

#define AG_OPUS_MAX_PACKET 4000
#define AG_OPUS_MAX_FRAME_SAMPLES (48000 * 60 / 1000)

void *
ag_opus_enc_create(const struct ag_format *fmt);
int
ag_opus_enc_encode(void *handle, const void *pcm, int frame_samples,
                   unsigned char *out, int max_out_bytes);
void
ag_opus_enc_destroy(void *handle);

void *
ag_opus_dec_create(const struct ag_format *fmt);
int
ag_opus_dec_decode(void *handle, const unsigned char *in, int in_bytes,
                   void *pcm_out, int max_frame_samples);
void
ag_opus_dec_destroy(void *handle);

#endif
