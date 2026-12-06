/**
 * audioguy: TCP full duplex audio
 */

#if !defined(AUDIOGUY_H)
#define AUDIOGUY_H

#include <stdint.h>

#define AG_HEADER_BYTES 8
#define AG_MAX_PAYLOAD (1024 * 1024)

#define AG_CODE_AUDIO 1
#define AG_CODE_FORMAT 2
#define AG_CODE_OPUS 3

#define AG_CODEC_PCM 0
#define AG_CODEC_OPUS 1

#define AG_DEFAULT_BITRATE 64000

struct ag_header
{
    uint16_t code;
    uint16_t flags;
    uint32_t bytes;
};

struct ag_format
{
    int rate;
    int channels;
    int frame_ms;
    int codec;
    int bitrate;
};

#endif
