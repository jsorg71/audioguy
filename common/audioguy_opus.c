/**
 * audioguy: opus codec helpers
 */

#include <stdio.h>
#include <opus/opus.h>

#include "audioguy_opus.h"

/*****************************************************************************/
void *
ag_opus_enc_create(const struct ag_format *fmt)
{
    OpusEncoder *enc;
    int error;

    enc = opus_encoder_create(fmt->rate, fmt->channels,
                              OPUS_APPLICATION_VOIP, &error);
    if ((enc == NULL) || (error != OPUS_OK))
    {
        fprintf(stderr, "ag_opus_enc_create: %s\n", opus_strerror(error));
        return NULL;
    }
    if (fmt->bitrate > 0)
    {
        error = opus_encoder_ctl(enc, OPUS_SET_BITRATE(fmt->bitrate));
        if (error != OPUS_OK)
        {
            fprintf(stderr, "ag_opus_enc_create: set bitrate %d failed: %s\n",
                    fmt->bitrate, opus_strerror(error));
        }
    }
    return enc;
}

/*****************************************************************************/
int
ag_opus_enc_encode(void *handle, const void *pcm, int frame_samples,
                   unsigned char *out, int max_out_bytes)
{
    int rv;

    rv = opus_encode((OpusEncoder *) handle, (const opus_int16 *) pcm,
                     frame_samples, out, max_out_bytes);
    if (rv < 0)
    {
        fprintf(stderr, "ag_opus_enc_encode: %s\n", opus_strerror(rv));
    }
    return rv;
}

/*****************************************************************************/
void
ag_opus_enc_destroy(void *handle)
{
    if (handle != NULL)
    {
        opus_encoder_destroy((OpusEncoder *) handle);
    }
}

/*****************************************************************************/
void *
ag_opus_dec_create(const struct ag_format *fmt)
{
    OpusDecoder *dec;
    int error;

    dec = opus_decoder_create(fmt->rate, fmt->channels, &error);
    if ((dec == NULL) || (error != OPUS_OK))
    {
        fprintf(stderr, "ag_opus_dec_create: %s\n", opus_strerror(error));
        return NULL;
    }
    return dec;
}

/*****************************************************************************/
int
ag_opus_dec_decode(void *handle, const unsigned char *in, int in_bytes,
                   void *pcm_out, int max_frame_samples)
{
    int rv;

    rv = opus_decode((OpusDecoder *) handle, in, in_bytes,
                     (opus_int16 *) pcm_out, max_frame_samples, 0);
    if (rv < 0)
    {
        fprintf(stderr, "ag_opus_dec_decode: %s\n", opus_strerror(rv));
    }
    return rv;
}

/*****************************************************************************/
void
ag_opus_dec_destroy(void *handle)
{
    if (handle != NULL)
    {
        opus_decoder_destroy((OpusDecoder *) handle);
    }
}
