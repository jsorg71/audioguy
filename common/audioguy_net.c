/**
 * audioguy: TCP helpers
 */

#include <stdio.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <netdb.h>
#include <sys/types.h>
#include <sys/socket.h>
#include <sys/ioctl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>

#include "audioguy_net.h"

/*****************************************************************************/
static void
net_set_nodelay(int sck)
{
    int option_value;

    option_value = 1;
    setsockopt(sck, IPPROTO_TCP, TCP_NODELAY, &option_value,
               sizeof(option_value));
}

/*****************************************************************************/
int
net_listen(const char *address, int port)
{
    int sck;
    int option_value;
    struct sockaddr_in sa;

    sck = socket(AF_INET, SOCK_STREAM, 0);
    if (sck < 0)
    {
        return -1;
    }
    option_value = 1;
    setsockopt(sck, SOL_SOCKET, SO_REUSEADDR, &option_value,
               sizeof(option_value));
    memset(&sa, 0, sizeof(sa));
    sa.sin_family = AF_INET;
    sa.sin_port = htons(port);
    sa.sin_addr.s_addr = htonl(INADDR_ANY);
    if (address != NULL)
    {
        struct hostent *he;

        he = gethostbyname(address);
        if (he == NULL)
        {
            close(sck);
            return -1;
        }
        memcpy(&sa.sin_addr, he->h_addr_list[0], sizeof(sa.sin_addr));
    }
    if (bind(sck, (struct sockaddr *) &sa, sizeof(sa)) != 0)
    {
        close(sck);
        return -1;
    }
    if (listen(sck, 2) != 0)
    {
        close(sck);
        return -1;
    }
    return sck;
}

/*****************************************************************************/
int
net_accept(int lsck)
{
    int sck;

    /* no EINTR retry, a signal means shut down */
    sck = accept(lsck, NULL, NULL);
    if (sck >= 0)
    {
        net_set_nodelay(sck);
    }
    return sck;
}

/*****************************************************************************/
int
net_connect(const char *host, int port)
{
    int sck;
    struct sockaddr_in sa;
    struct hostent *he;

    he = gethostbyname(host);
    if (he == NULL)
    {
        return -1;
    }
    sck = socket(AF_INET, SOCK_STREAM, 0);
    if (sck < 0)
    {
        return -1;
    }
    memset(&sa, 0, sizeof(sa));
    sa.sin_family = AF_INET;
    sa.sin_port = htons(port);
    memcpy(&sa.sin_addr, he->h_addr_list[0], sizeof(sa.sin_addr));
    if (connect(sck, (struct sockaddr *) &sa, sizeof(sa)) != 0)
    {
        close(sck);
        return -1;
    }
    net_set_nodelay(sck);
    return sck;
}

/*****************************************************************************/
int
net_send_all(int sck, const void *data, int bytes)
{
    const char *ptr;
    ssize_t sent;

    ptr = (const char *) data;
    while (bytes > 0)
    {
        sent = send(sck, ptr, bytes, MSG_NOSIGNAL);
        if (sent < 0)
        {
            if (errno == EINTR)
            {
                continue;
            }
            return 1;
        }
        ptr += sent;
        bytes -= sent;
    }
    return 0;
}

/*****************************************************************************/
int
net_recv_all(int sck, void *data, int bytes)
{
    char *ptr;
    ssize_t recvd;

    ptr = (char *) data;
    while (bytes > 0)
    {
        recvd = recv(sck, ptr, bytes, 0);
        if (recvd < 0)
        {
            if (errno == EINTR)
            {
                continue;
            }
            return 1;
        }
        if (recvd == 0)
        {
            return 1;
        }
        ptr += recvd;
        bytes -= recvd;
    }
    return 0;
}

/*****************************************************************************/
/* header: uint16 code, uint16 flags, uint32 bytes, little endian */
int
net_send_msg(int sck, int code, const void *data, int bytes)
{
    unsigned char hdr[AG_HEADER_BYTES];

    hdr[0] = code & 0xFF;
    hdr[1] = (code >> 8) & 0xFF;
    hdr[2] = 0;
    hdr[3] = 0;
    hdr[4] = bytes & 0xFF;
    hdr[5] = (bytes >> 8) & 0xFF;
    hdr[6] = (bytes >> 16) & 0xFF;
    hdr[7] = (bytes >> 24) & 0xFF;
    if (net_send_all(sck, hdr, AG_HEADER_BYTES) != 0)
    {
        return 1;
    }
    if (bytes > 0)
    {
        return net_send_all(sck, data, bytes);
    }
    return 0;
}

/*****************************************************************************/
int
net_recv_header(int sck, struct ag_header *hdr)
{
    unsigned char h[AG_HEADER_BYTES];

    if (net_recv_all(sck, h, AG_HEADER_BYTES) != 0)
    {
        return 1;
    }
    hdr->code = h[0] | (h[1] << 8);
    hdr->flags = h[2] | (h[3] << 8);
    hdr->bytes = ((uint32_t) h[4]) | ((uint32_t) h[5] << 8) |
                 ((uint32_t) h[6] << 16) | ((uint32_t) h[7] << 24);
    return 0;
}

/*****************************************************************************/
int
net_rx_bytes_avail(int sck)
{
    int avail;

    avail = 0;
    if (ioctl(sck, FIONREAD, &avail) != 0)
    {
        return 0;
    }
    return avail;
}
