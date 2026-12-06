/**
 * audioguy: TCP helpers
 */

#if !defined(AUDIOGUY_NET_H)
#define AUDIOGUY_NET_H

#include "audioguy.h"

int
net_listen(const char *address, int port);
int
net_accept(int lsck);
int
net_connect(const char *host, int port);
int
net_send_all(int sck, const void *data, int bytes);
int
net_recv_all(int sck, void *data, int bytes);
int
net_send_msg(int sck, int code, const void *data, int bytes);
int
net_recv_header(int sck, struct ag_header *hdr);
int
net_rx_bytes_avail(int sck);

#endif
