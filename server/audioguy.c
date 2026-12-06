/**
 * audioguy: TCP full duplex audio server
 *
 * listens (or connects with -c), then captures audio and sends it over
 * TCP while playing audio received from TCP
 */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <signal.h>
#include <unistd.h>
#include <pthread.h>
#include <sys/socket.h>

#include "audioguy.h"
#include "audioguy_net.h"
#include "audioguy_pa.h"
#include "audioguy_opus.h"

static volatile int g_term = 0;     /* current session should end */
static volatile int g_shutdown = 0; /* whole process should exit */
static int g_sck = -1;
static struct ag_format g_fmt;

/*****************************************************************************/
static void
sig_handler(int sig)
{
    (void) sig;
    g_shutdown = 1;
    g_term = 1;
    if (g_sck >= 0)
    {
        shutdown(g_sck, SHUT_RDWR);
    }
}

/*****************************************************************************/
static void *
capture_thread(void *arg)
{
    void *pa;
    void *enc;
    char *data;
    unsigned char *opus_buf;
    int frame_samples;
    int bytes;
    int enc_bytes;

    (void) arg;
    frame_samples = g_fmt.rate * g_fmt.frame_ms / 1000;
    bytes = frame_samples * g_fmt.channels * 2;
    data = (char *) malloc(bytes);
    opus_buf = NULL;
    enc = NULL;
    if (g_fmt.codec == AG_CODEC_OPUS)
    {
        opus_buf = (unsigned char *) malloc(AG_OPUS_MAX_PACKET);
        enc = ag_opus_enc_create(&g_fmt);
    }
    pa = ag_pa_capture_open("audioguy", &g_fmt);
    if ((data != NULL) && (pa != NULL) &&
        ((g_fmt.codec != AG_CODEC_OPUS) ||
         ((opus_buf != NULL) && (enc != NULL))))
    {
        while (!g_term)
        {
            if (ag_pa_capture_read(pa, data, bytes) != 0)
            {
                break;
            }
            if (g_fmt.codec == AG_CODEC_OPUS)
            {
                enc_bytes = ag_opus_enc_encode(enc, data, frame_samples,
                                               opus_buf, AG_OPUS_MAX_PACKET);
                if (enc_bytes < 0)
                {
                    break;
                }
                if (net_send_msg(g_sck, AG_CODE_OPUS,
                                 opus_buf, enc_bytes) != 0)
                {
                    break;
                }
            }
            else
            {
                if (net_send_msg(g_sck, AG_CODE_AUDIO, data, bytes) != 0)
                {
                    break;
                }
            }
        }
    }
    g_term = 1;
    shutdown(g_sck, SHUT_RDWR);
    ag_pa_close(pa);
    ag_opus_enc_destroy(enc);
    free(opus_buf);
    free(data);
    return NULL;
}

/*****************************************************************************/
static void *
play_thread(void *arg)
{
    void *pa;
    void *dec;
    char *data;
    char *pcm_buf;
    int pcm_max_bytes;
    int dec_samples;
    int max_latency_ms;
    int frame_count;
    int avail;
    int drop_thresh;
    struct ag_header hdr;

    (void) arg;
    pcm_max_bytes = AG_OPUS_MAX_FRAME_SAMPLES * g_fmt.channels * 2;
    max_latency_ms = g_fmt.frame_ms * 5;
    if (max_latency_ms < 80)
    {
        max_latency_ms = 80;
    }
    frame_count = 0;
    data = (char *) malloc(AG_MAX_PAYLOAD);
    pcm_buf = (char *) malloc(pcm_max_bytes);
    dec = NULL;
    pa = ag_pa_play_open("audioguy", &g_fmt);
    if ((data != NULL) && (pcm_buf != NULL) && (pa != NULL))
    {
        while (!g_term)
        {
            if (net_recv_header(g_sck, &hdr) != 0)
            {
                break;
            }
            if (hdr.bytes > AG_MAX_PAYLOAD)
            {
                fprintf(stderr, "play_thread: payload too big %u\n",
                        (unsigned int) hdr.bytes);
                break;
            }
            if (net_recv_all(g_sck, data, hdr.bytes) != 0)
            {
                break;
            }
            if ((hdr.code != AG_CODE_AUDIO) && (hdr.code != AG_CODE_OPUS))
            {
                continue;
            }
            if (hdr.bytes == 0)
            {
                continue;
            }
            /* drop stale frame if socket backlog or playback latency grew */
            avail = net_rx_bytes_avail(g_sck);
            drop_thresh = (int) (AG_HEADER_BYTES + hdr.bytes) * 3;
            if (avail > drop_thresh)
            {
                continue;
            }
            frame_count++;
            if ((frame_count % 5) == 0)
            {
                if (ag_pa_play_latency_ms(pa) > max_latency_ms)
                {
                    continue;
                }
            }
            if (hdr.code == AG_CODE_AUDIO)
            {
                if (ag_pa_play_write(pa, data, hdr.bytes) != 0)
                {
                    break;
                }
            }
            else if (hdr.code == AG_CODE_OPUS)
            {
                if (dec == NULL)
                {
                    dec = ag_opus_dec_create(&g_fmt);
                    if (dec == NULL)
                    {
                        break;
                    }
                }
                dec_samples = ag_opus_dec_decode(dec, (unsigned char *) data,
                                                 hdr.bytes, pcm_buf,
                                                 AG_OPUS_MAX_FRAME_SAMPLES);
                if (dec_samples < 0)
                {
                    break;
                }
                if (dec_samples > 0)
                {
                    if (ag_pa_play_write(pa, pcm_buf,
                                         dec_samples * g_fmt.channels * 2) != 0)
                    {
                        break;
                    }
                }
            }
        }
    }
    g_term = 1;
    shutdown(g_sck, SHUT_RDWR);
    ag_pa_close(pa);
    ag_opus_dec_destroy(dec);
    free(pcm_buf);
    free(data);
    return NULL;
}

/*****************************************************************************/
/* run one connection on g_sck until either side ends, then close it */
static void
run_session(void)
{
    pthread_t cap_thread;
    pthread_t ply_thread;

    printf("run_session: connected, codec %s rate %d channels %d frame %d ms"
           " bitrate %d\n",
           (g_fmt.codec == AG_CODEC_OPUS) ? "opus" : "pcm",
           g_fmt.rate, g_fmt.channels, g_fmt.frame_ms, g_fmt.bitrate);
    g_term = g_shutdown;
    pthread_create(&cap_thread, NULL, capture_thread, NULL);
    pthread_create(&ply_thread, NULL, play_thread, NULL);
    pthread_join(cap_thread, NULL);
    pthread_join(ply_thread, NULL);
    close(g_sck);
    g_sck = -1;
    printf("run_session: disconnected\n");
}

/*****************************************************************************/
static void
usage(const char *prog)
{
    printf("usage: %s [options]\n", prog);
    printf("  -l <address>  listen address (default any)\n");
    printf("  -c <host>     connect to host instead of listening\n");
    printf("  -p <port>     port (default 5000)\n");
    printf("  -r <rate>     sample rate (default 48000)\n");
    printf("  -n <chans>    channels (default 2)\n");
    printf("  -f <ms>       frame ms (default 20)\n");
    printf("  -b <bps>      opus bitrate (default 64000)\n");
    printf("  -u            send uncompressed S16LE PCM instead of opus\n");
}

/*****************************************************************************/
int
main(int argc, char **argv)
{
    int opt;
    int port;
    int lsck;
    const char *listen_addr;
    const char *connect_host;
    struct sigaction sa;

    port = 5000;
    listen_addr = NULL;
    connect_host = NULL;
    g_fmt.rate = 48000;
    g_fmt.channels = 2;
    g_fmt.frame_ms = 20;
    g_fmt.codec = AG_CODEC_OPUS;
    g_fmt.bitrate = AG_DEFAULT_BITRATE;
    while ((opt = getopt(argc, argv, "l:c:p:r:n:f:b:uh")) != -1)
    {
        switch (opt)
        {
            case 'l':
                listen_addr = optarg;
                break;
            case 'c':
                connect_host = optarg;
                break;
            case 'p':
                port = atoi(optarg);
                break;
            case 'r':
                g_fmt.rate = atoi(optarg);
                break;
            case 'n':
                g_fmt.channels = atoi(optarg);
                break;
            case 'f':
                g_fmt.frame_ms = atoi(optarg);
                break;
            case 'b':
                g_fmt.bitrate = atoi(optarg);
                break;
            case 'u':
                g_fmt.codec = AG_CODEC_PCM;
                break;
            default:
                usage(argv[0]);
                return 1;
        }
    }

    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = sig_handler;
    sigaction(SIGINT, &sa, NULL);
    sigaction(SIGTERM, &sa, NULL);
    sigaction(SIGUSR1, &sa, NULL);
    sigaction(SIGUSR2, &sa, NULL);
    signal(SIGPIPE, SIG_IGN);

    if (connect_host != NULL)
    {
        printf("main: connecting to %s:%d\n", connect_host, port);
        g_sck = net_connect(connect_host, port);
        if (g_sck < 0)
        {
            fprintf(stderr, "main: connect failed\n");
            return 1;
        }
        run_session();
        return 0;
    }

    lsck = net_listen(listen_addr, port);
    if (lsck < 0)
    {
        fprintf(stderr, "main: listen on port %d failed\n", port);
        return 1;
    }
    while (!g_shutdown)
    {
        printf("main: listening on port %d\n", port);
        g_sck = net_accept(lsck);
        if (g_sck < 0)
        {
            if (g_shutdown)
            {
                break;
            }
            fprintf(stderr, "main: accept failed\n");
            usleep(100 * 1000);
            continue;
        }
        run_session();
    }
    close(lsck);
    printf("main: shutdown by signal\n");
    return 0;
}
